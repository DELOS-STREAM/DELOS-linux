// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cstdint>
struct SDL_Window;
union SDL_Event;
class SdlInputHandler;
namespace DelosIpc {
bool enabled();
bool ownsGameplay();
void conflict(int currentApp, int requestedApp);
bool initialize();
void startupStage(const char* stage);
int probe();
int appId();
void connected();
void videoConfigured(int format, int width, int height, int fps);
void audioState(bool ready, int channels, int rate);
void decoded();
void presented(uint64_t durationUs);
void decoderConfigured(const char* decoder, const char* renderer,
                       bool hardware);
void failed(int code);
void tick(SDL_Window*, SdlInputHandler*);
bool intercept(const SDL_Event&);
void shutdown();
}  // namespace DelosIpc
