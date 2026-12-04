// SPDX-License-Identifier: GPL-3.0-or-later
// Control/telemetry only. Upstream owns every video/audio buffer and media
// thread.
#include "delosipc.h"

#include <poll.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#include <QHash>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QQueue>
#include <QSet>
#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <mutex>
#include <thread>

#include "streaming/input/input.h"

namespace {
using Clock = std::chrono::steady_clock;
std::atomic<bool> active{false}, stopping{false}, connection{false},
    menu{false}, exiting{false}, closingSent{false};
std::atomic<int> selectedApp{0}, errorCode{0}, errorSent{0}, currentGame{0},
    wantedGame{0};
std::atomic<uint64_t> decodeCount{0}, presentCount{0}, renderUs{0};
std::atomic<bool> gameplay{true}, focused{false}, captured{false};
std::atomic<uint32_t> windowId{0};
std::atomic<int> videoFormat{0}, videoWidth{0}, videoHeight{0}, targetFps{0},
    audioReady{-1}, audioChannels{0}, audioRate{0};
std::thread worker;
std::mutex metadataLock, commandLock;
QString decoderName, rendererName, displayBackend;
bool hardwareDecode = false;
std::deque<QJsonObject> commands;
QString sessionId, generation;
uint64_t sequence = 0;
QHash<QString, QByteArray> inFlight;
QHash<QString, QPair<QByteArray, QJsonObject>> results;
QQueue<QString> resultOrder;
int fd = -1;
Clock::time_point epoch;
QString ns() {
  return QString::number(
      std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now() - epoch)
          .count());
}
// QJson validates syntax; pre-scan rejects duplicate keys and bounds nesting
// before allocation.
bool strict(const QByteArray& bytes, QJsonObject& out) {
  if (bytes.size() > 65535) return false;
  QList<QSet<QString>> keys;
  bool string = false, escaped = false;
  int start = 0;
  for (int i = 0; i < bytes.size(); ++i) {
    char c = bytes[i];
    if (string) {
      if (escaped) {
        escaped = false;
        continue;
      }
      if (c == '\\') {
        escaped = true;
        continue;
      }
      if (c == '"') {
        string = false;
        int j = i + 1;
        while (j < bytes.size() &&
               (bytes[j] == ' ' || bytes[j] == '\r' || bytes[j] == '\t'))
          j++;
        if (j < bytes.size() && bytes[j] == ':' && !keys.isEmpty()) {
          auto token = QJsonDocument::fromJson(
              "[" + bytes.mid(start, i - start + 1) + "]");
          if (token.isNull() || !token.isArray()) return false;
          QString key = token.array()[0].toString();
          if (keys.last().contains(key)) return false;
          keys.last().insert(key);
        }
      }
    } else if (c == '"') {
      string = true;
      start = i;
    } else if (c == '{' || c == '[') {
      keys.append(QSet<QString>());
      if (keys.size() > 16) return false;
    } else if (c == '}' || c == ']') {
      if (keys.isEmpty()) return false;
      keys.removeLast();
    }
  }
  QJsonParseError error;
  auto doc = QJsonDocument::fromJson(bytes, &error);
  if (error.error != QJsonParseError::NoError || !doc.isObject()) return false;
  // Reject invalid UTF-8 instead of allowing replacement characters.
  if (QString::fromUtf8(bytes).toUtf8() != bytes) return false;
  out = doc.object();
  return true;
}
bool writeObject(QJsonObject object) {
  object["major"] = 1;
  object["minor"] = 0;
  object["sessionId"] = sessionId;
  object["generation"] = generation;
  object["sequence"] = QString::number(++sequence);
  object["monotonicNs"] = ns();
  object["clockDomain"] = "worker-session";
  QByteArray bytes =
      QJsonDocument(object).toJson(QJsonDocument::Compact) + "\n";
  if (bytes.size() > 65536) return false;
  int offset = 0;
  auto deadline = Clock::now() + std::chrono::seconds(1);
  while (offset < bytes.size()) {
    if (Clock::now() > deadline) return false;
    pollfd p{fd, POLLOUT, 0};
    if (::poll(&p, 1, 1000) <= 0) return false;
    int n = ::send(fd, bytes.data() + offset, bytes.size() - offset,
                   MSG_NOSIGNAL | MSG_DONTWAIT);
    if (n <= 0) {
      if (errno == EAGAIN || errno == EINTR) continue;
      return false;
    }
    offset += n;
  }
  return true;
}
QJsonObject caps() {
  QJsonArray controls{"inputMode"};
  if (qgetenv("DELOS_IPC_PROBE") == "1") {
    controls.append("probeExit");
    controls.append("probeFailure");
  }
  return {{"codecs", QJsonArray{"H264", "HEVC"}},
          {"readiness", true},
          {"statistics", true},
          {"inputOwnership", true},
          {"remoteQuit", false},
          {"evidence", "runtime-unknown"},
          {"liveControls", controls},
          {"presentationEvidence", "upstream-render-call-returned"}};
}
void response(const QJsonObject& command, QString code,
              QJsonObject payload = {}) {
  payload["status"] = code;
  QString id = command["requestId"].toString();
  QJsonObject reply{
      {"type", "result"}, {"requestId", id}, {"payload", payload}};
  if (!results.contains(id)) {
    results.insert(id, qMakePair(inFlight.take(id), reply));
    resultOrder.enqueue(id);
    if (resultOrder.size() > 64) results.remove(resultOrder.dequeue());
  }
  if (!writeObject(reply)) stopping = true;
}
void requestStop() {
  stopping = true;
  SDL_Event event{};
  event.type = SDL_QUIT;
  SDL_PushEvent(&event);
}
void loop(bool probe) {
  QByteArray pending;
  bool started = false, ready = false;
  int lastError = 0;
  auto sample = Clock::now();
  while (!stopping.load()) {
    pollfd p{fd, POLLIN, 0};
    int result = ::poll(&p, 1, 50);
    if (result < 0 && errno != EINTR) break;
    if (result > 0) {
      char buffer[4096];
      int count = ::recv(fd, buffer, sizeof(buffer), 0);
      if (count <= 0) break;
      pending.append(buffer, count);
      while (pending.contains('\n')) {
        int length = pending.indexOf('\n');
        QByteArray line = pending.left(length);
        pending.remove(0, length + 1);
        QJsonObject message;
        if (!strict(line, message) ||
            (!message["major"].isDouble() ||
             message["major"].toDouble() != 1.0) ||
            message["sessionId"].toString() != sessionId ||
            message["generation"].toString() != generation ||
            !message["requestId"].isString()) {
          requestStop();
          break;
        }
        QString id = message["requestId"].toString();
        QByteArray fingerprint =
            QJsonDocument(message).toJson(QJsonDocument::Compact);
        if (results.contains(id)) {
          if (results[id].first == fingerprint)
            writeObject(results[id].second);
          else
            writeObject(
                {{"type", "result"},
                 {"requestId", id},
                 {"payload", QJsonObject{{"status", "INVALID_REQUEST"}}}});
          continue;
        }
        if (inFlight.contains(id)) {
          if (inFlight[id] != fingerprint)
            writeObject(
                {{"type", "result"},
                 {"requestId", id},
                 {"payload", QJsonObject{{"status", "INVALID_REQUEST"}}}});
          continue;
        }
        if (inFlight.size() >= 32) {
          writeObject({{"type", "result"},
                       {"requestId", id},
                       {"payload", QJsonObject{{"status", "BUSY"}}}});
          continue;
        }
        inFlight.insert(id, fingerprint);
        QString type = message["type"].toString();
        if (type == "hello.result") {
          response(message, "APPLIED", caps());
        } else if (type == "capabilities" || type == "ping")
          response(message, "APPLIED",
                   type == "capabilities" ? caps() : QJsonObject{});
        else if (type == "start" && !started) {
          auto payload = message["payload"].toObject();
          int id = payload["appId"].toInt();
          if (id <= 0 || payload["appId"].toDouble() != id) {
            response(message, "INVALID_REQUEST");
            continue;
          }
          selectedApp = id;
          started = true;
          response(message, "APPLIED");
        } else if (type == "disconnect") {
          response(message, "ACCEPTED");
          requestStop();
        } else if (type == "probeExit" && probe) {
          response(message, "APPLIED");
          exiting = true;
        } else if (type == "probeFailure" && probe) {
          response(message, "APPLIED");
          currentGame = 43;
          wantedGame = selectedApp.load();
          errorCode = -2000000003;
          exiting = true;
        } else if (type == "inputMode") {
          QString mode = message["payload"].toObject()["mode"].toString();
          if (mode != "GUI" && mode != "GAMEPLAY")
            response(message, "INVALID_REQUEST");
          else if (probe || !connection.load())
            response(message, "NOT_READY");
          else {
            bool busy;
            {
              std::lock_guard<std::mutex> guard(commandLock);
              busy = commands.size() >= 32;
              if (!busy) commands.push_back(message);
            }
            if (busy)
              response(message, "BUSY");
            else {
              SDL_Event wake{};
              wake.type = SDL_USEREVENT;
              wake.user.code = 197;
              SDL_PushEvent(&wake);
            }
          }
        } else
          response(message, "UNSUPPORTED");
      }
      if (pending.size() > 65535) break;
    }
    // Drain SDL-owner acknowledgements on this control thread, never
    // socket-write on SDL/media threads.
    std::deque<QJsonObject> replies;
    {
      std::lock_guard<std::mutex> guard(commandLock);
      auto it = commands.begin();
      while (it != commands.end()) {
        if (it->contains("_status")) {
          replies.push_back(*it);
          it = commands.erase(it);
        } else
          ++it;
      }
    }
    for (auto reply : replies)
      response(reply, reply["_status"].toString(),
               reply["_applied"].toObject());
    if (menu.exchange(false))
      writeObject({{"type", "menuRequested"}, {"payload", QJsonObject{}}});
    if (!ready && connection.load() && decodeCount.load() > 0 &&
        presentCount.load() > 0) {
      ready = true;
      writeObject(
          {{"type", "state"},
           {"payload", QJsonObject{{"state", "STREAMING"},
                                   {"connectionReady", true},
                                   {"firstDecodedFrame", true},
                                   {"firstPresentationSubmission", true},
                                   {"presentationEvidence",
                                    "upstream-render-call-returned"},
                                   {"audioReady", QJsonValue()}}}});
    }
    if (errorCode.load() != lastError) {
      lastError = errorCode.load();
      QString code = lastError == -2000000003   ? "HOST_CONFLICT"
                     : lastError == -2000000005 ? "APP_NOT_FOUND" : lastError == -2000000006 ? "APP_VALIDATION_FAILED" : lastError == -2000000002 ? "HOST_LOOKUP_TIMEOUT"
                                                : "CONNECTION_FAILED";
      QJsonObject details{{"nativeCode", QString::number(lastError)}};
      if (lastError == -2000000003) {
        details["currentAppId"] = QString::number(currentGame.load());
        details["requestedAppId"] = QString::number(wantedGame.load());
      }
      if (writeObject(
              {{"type", "error"},
               {"payload", QJsonObject{{"code", code},
                                       {"stage", lastError == -2000000003
                                                     ? "host-conflict"
                                                     : "native-connection"},
                                       {"details", details}}}}))
        errorSent = lastError;
    }
    if (exiting.load()) {
      writeObject(
          {{"type", "state"}, {"payload", QJsonObject{{"state", "ENDED"}}}});
      closingSent = true;
      break;
    }
    if (Clock::now() - sample >= std::chrono::seconds(1)) {
      QJsonObject data{
          {"decodedFrames", QString::number(decodeCount.load())},
          {"submittedFrames", QString::number(presentCount.load())},
          {"renderCallUs", QString::number(renderUs.load())},
          {"connectionReady", connection.load()},
          {"focused", focused.load()},
          {"captureActive", captured.load()},
          {"windowId", windowId.load()
                           ? QJsonValue(QString::number(windowId.load()))
                           : QJsonValue()},
          {"inputMode", gameplay.load() ? "GAMEPLAY" : "GUI"},
          {"videoFormat", videoFormat.load()
                              ? QJsonValue(QString::number(videoFormat.load()))
                              : QJsonValue()},
          {"videoWidth", videoWidth.load()
                             ? QJsonValue(QString::number(videoWidth.load()))
                             : QJsonValue()},
          {"videoHeight", videoHeight.load()
                              ? QJsonValue(QString::number(videoHeight.load()))
                              : QJsonValue()},
          {"targetFps", targetFps.load()
                            ? QJsonValue(QString::number(targetFps.load()))
                            : QJsonValue()},
          {"audioReady", audioReady.load() < 0
                             ? QJsonValue()
                             : QJsonValue(audioReady.load() > 0)},
          {"audioChannels", audioChannels.load() ? QJsonValue(QString::number(
                                                       audioChannels.load()))
                                                 : QJsonValue()},
          {"audioRate", audioRate.load()
                            ? QJsonValue(QString::number(audioRate.load()))
                            : QJsonValue()},
          {"audioLatencyMs", QJsonValue()},
          {"gpuMs", QJsonValue()},
          {"droppedFrames", QJsonValue()},
          {"source", "native-cumulative"}};
      {
        std::lock_guard<std::mutex> guard(metadataLock);
        data["displayBackend"] = displayBackend;
        data["decoder"] = decoderName;
        data["renderer"] = rendererName;
        data["hardwareDecode"] =
            decoderName.isEmpty() ? QJsonValue() : QJsonValue(hardwareDecode);
      }
      if (!writeObject({{"type", "statistics"}, {"payload", data}})) break;
      sample = Clock::now();
    }
  }
  requestStop();
  ::shutdown(fd, SHUT_RDWR);
  ::close(fd);
  fd = -1;
  // Qt may be searching for a host and not pumping SDL yet. Bounded
  // parent-death cleanup even then.
  if (!probe) {
    for (int i = 0; i < 40 && !exiting.load(); ++i)
      std::this_thread::sleep_for(std::chrono::milliseconds(50));
    if (!exiting.load()) ::_exit(2);
  }
}
bool bootstrap(bool probe) {
  DelosIpc::startupStage("stdin-bootstrap");
  QByteArray data;
  auto deadline = Clock::now() + std::chrono::seconds(5);
  while (!data.contains('\n') && data.size() < 4096 &&
         Clock::now() < deadline) {
    pollfd p{STDIN_FILENO, POLLIN, 0};
    if (::poll(&p, 1, 100) <= 0) continue;
    char b;
    if (::read(STDIN_FILENO, &b, 1) != 1) return false;
    data.append(b);
  }
  QJsonObject setup;
  if (!data.endsWith('\n') || !strict(data.trimmed(), setup)) return false;
  QString token = setup["token"].toString();
  sessionId = setup["sessionId"].toString();
  generation = setup["generation"].toString();
  QByteArray path = setup["socket"].toString().toUtf8();
  if (token.size() != 64 || sessionId.isEmpty() || generation.isEmpty() ||
      path.isEmpty() || path.size() >= int(sizeof(sockaddr_un::sun_path)))
    return false;
  fd = ::socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
  if (fd < 0) return false;
  sockaddr_un address{};
  address.sun_family = AF_UNIX;
  std::memcpy(address.sun_path, path.data(), path.size());
  if (::connect(fd, reinterpret_cast<sockaddr*>(&address), sizeof(address)) !=
      0) {
    ::close(fd);
    return false;
  }
  ucred peer{};
  socklen_t size = sizeof(peer);
  if (::getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &peer, &size) != 0 ||
      peer.uid != ::getuid()) {
    ::close(fd);
    return false;
  }
  DelosIpc::startupStage("ipc-connected");
  epoch = Clock::now();
  active = true;
  std::atexit(DelosIpc::shutdown);
  if (!writeObject({{"type", "hello"},
                    {"payload",
                     QJsonObject{{"token", token},
                                 {"workerBuild", "moonlight-6.2.0-delos-ipc1"},
                                 {"capabilities", caps()},
                                 {"probe", probe}}}}))
    return false;
  worker = std::thread(loop, probe);
  deadline = Clock::now() + std::chrono::seconds(5);
  while (selectedApp.load() == 0 && !stopping.load() && Clock::now() < deadline)
    std::this_thread::sleep_for(std::chrono::milliseconds(5));
  if (selectedApp.load() == 0) {
    stopping = true;
    return false;
  }
  DelosIpc::startupStage("start-accepted");
  return true;
}
}  // namespace
namespace DelosIpc {
void startupStage(const char* stage) {
  // Fixed caller-owned labels only: never bootstrap, profile, arguments or tokens.
  ::dprintf(STDERR_FILENO, "DELOS startup: %s\n", stage);
}
bool enabled() { return active.load(); }
bool ownsGameplay() { return !active.load() || gameplay.load(); }
void conflict(int currentApp, int requestedApp) {
  if (active) {
    currentGame = currentApp;
    wantedGame = requestedApp;
    errorCode = -2000000003;
  }
}
bool initialize() {
  if (qgetenv("DELOS_EXPERIMENTAL_IPC") != "1") return true;
  if (!bootstrap(false)) return false;
  // Explicit fault injection for startup regression tests; no protocol capability.
  bool valid = false;
  int delay = qgetenv("DELOS_IPC_TEST_INIT_DELAY_MS").toInt(&valid);
  if (valid && delay > 0 && delay <= 10000) {
    startupStage("test-delayed-initialization");
    auto end = Clock::now() + std::chrono::milliseconds(delay);
    while (Clock::now() < end && !stopping.load())
      std::this_thread::sleep_for(std::chrono::milliseconds(10));
  }
  return !stopping.load();
}
int probe() {
  bool ok = bootstrap(true);
  if (worker.joinable()) worker.join();
  return ok ? 0 : 2;
}
int appId() { return selectedApp.load(); }
void connected() {
  if (active) connection = true;
}
void videoConfigured(int format, int width, int height, int fps) {
  if (active) {
    videoFormat = format;
    videoWidth = width;
    videoHeight = height;
    targetFps = fps;
  }
}
void audioState(bool ready, int channels, int rate) {
  if (active) {
    audioReady = ready ? 1 : 0;
    audioChannels = channels;
    audioRate = rate;
  }
}
void decoded() {
  if (active && decodeCount.fetch_add(1, std::memory_order_relaxed) == 0)
    startupStage("first-decoded-frame");
}
void presented(uint64_t us) {
  if (active) {
    if (presentCount.fetch_add(1, std::memory_order_relaxed) == 0)
      startupStage("first-render-call-returned");
    renderUs.fetch_add(us, std::memory_order_relaxed);
  }
}
void decoderConfigured(const char* decoder, const char* renderer,
                       bool hardware) {
  if (active) {
    std::lock_guard<std::mutex> guard(metadataLock);
    decoderName = QString::fromUtf8(decoder);
    rendererName = QString::fromUtf8(renderer);
    hardwareDecode = hardware;
  }
}
void failed(int code) {
  if (active) errorCode = code == 0 ? -1 : code;
}
void tick(SDL_Window* window, SdlInputHandler* input) {
  if (!active) return;
  const Uint32 flags = SDL_GetWindowFlags(window);
  static Uint32 previousFlags = ~Uint32(0);
  static int reports = 0;
  if (flags != previousFlags && reports++ < 64) {
    int x, y, w, h;
    SDL_GetWindowPosition(window, &x, &y);
    SDL_GetWindowSize(window, &w, &h);
    ::dprintf(STDERR_FILENO,
      "DELOS window: id=%u driver=%s shown=%d hidden=%d minimized=%d focus=%d fullscreen=%d display=%d geometry=%d,%d,%d,%d flags=%u\n",
      SDL_GetWindowID(window), SDL_GetCurrentVideoDriver(),
      !!(flags & SDL_WINDOW_SHOWN), !!(flags & SDL_WINDOW_HIDDEN),
      !!(flags & SDL_WINDOW_MINIMIZED), !!(flags & SDL_WINDOW_INPUT_FOCUS),
      !!(flags & SDL_WINDOW_FULLSCREEN), SDL_GetWindowDisplayIndex(window), x, y, w, h, flags);
    previousFlags = flags;
  }
  focused = (flags & SDL_WINDOW_INPUT_FOCUS) != 0;
  windowId = SDL_GetWindowID(window);
  captured = input->isCaptureActive();
  static bool backendReported = false;
  if (!backendReported) {
    std::lock_guard<std::mutex> lock(metadataLock);
    displayBackend = QString::fromUtf8(SDL_GetCurrentVideoDriver());
    backendReported = true;
  }
  if (stopping.load()) {
    SDL_Event quit{};
    quit.type = SDL_QUIT;
    SDL_PushEvent(&quit);
    return;
  }
  static bool previouslyGameplay = true;
  if (!gameplay.load()) {
    if (previouslyGameplay) input->delosReleaseAllInputs();
    input->setCaptureActive(false);
  }
  previouslyGameplay = gameplay.load();
  std::lock_guard<std::mutex> guard(commandLock);
  for (auto& command : commands) {
    if (command.contains("_status")) continue;
    QString mode = command["payload"].toObject()["mode"].toString();
    if (mode == "GUI") {
      input->delosReleaseAllInputs();
      input->setCaptureActive(false);
      gameplay = false;
      command["_status"] = "APPLIED";
    } else {
      SDL_RaiseWindow(window);
      if (focused.load()) {
        input->setCaptureActive(true);
        gameplay = input->isCaptureActive();
        if (gameplay.load()) input->delosResumeAxes();
        command["_status"] = gameplay.load() ? "APPLIED" : "CAPTURE_FAILED";
      } else
        command["_status"] = "FOCUS_REQUIRED";
    }
    command["_applied"] =
        QJsonObject{{"mode", gameplay.load() ? "GAMEPLAY" : "GUI"},
                    {"focused", focused.load()},
                    {"captureActive", input->isCaptureActive()}};
  }
}
bool intercept(const SDL_Event& event) {
  if (!active) return false;
  if (event.type == SDL_CONTROLLERBUTTONDOWN &&
      event.cbutton.button == SDL_CONTROLLER_BUTTON_GUIDE) {
    menu = true;
    gameplay = false;
    return true;
  }
  if (event.type == SDL_KEYDOWN && event.key.keysym.sym == SDLK_F10 &&
      (event.key.keysym.mod & KMOD_CTRL) && (event.key.keysym.mod & KMOD_ALT)) {
    menu = true;
    gameplay = false;
    return true;
  }
  if (event.type == SDL_WINDOWEVENT &&
      event.window.event == SDL_WINDOWEVENT_FOCUS_LOST) {
    gameplay = false;
  }
  if (gameplay.load()) return false;
  switch (event.type) {
    case SDL_KEYDOWN:
    case SDL_KEYUP:
    case SDL_TEXTINPUT:
    case SDL_MOUSEMOTION:
    case SDL_MOUSEBUTTONDOWN:
    case SDL_MOUSEBUTTONUP:
    case SDL_MOUSEWHEEL:
    case SDL_CONTROLLERAXISMOTION:
    case SDL_CONTROLLERBUTTONDOWN:
    case SDL_CONTROLLERBUTTONUP:
    case SDL_CONTROLLERSENSORUPDATE:
    case SDL_CONTROLLERTOUCHPADDOWN:
    case SDL_CONTROLLERTOUCHPADUP:
    case SDL_CONTROLLERTOUCHPADMOTION:
    case SDL_FINGERDOWN:
    case SDL_FINGERUP:
    case SDL_FINGERMOTION:
      return true;
    default:
      return false;
  }
}
void shutdown() {
  exiting = true;
  if (worker.joinable())
    for (int i = 0; i < 40 && !closingSent.load() && !stopping.load(); ++i)
      std::this_thread::sleep_for(std::chrono::milliseconds(5));
  stopping = true;
  if (fd >= 0) ::shutdown(fd, SHUT_RDWR);
  if (worker.joinable()) worker.join();
}
}  // namespace DelosIpc
