// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.cert.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.*;
/** Explicit export of an already-paired identity into an owner-private test profile. */
public final class Profiles {
  private Profiles() {}
  static void prepare(Map<String, String> options) throws Exception {
    Set<String> known = Set.of("output", "client-cert", "client-key", "server-cert",
        "client-id-file", "server-id", "host", "app-id", "title", "port");
    if (!known.containsAll(options.keySet()))
      throw new IllegalArgumentException("Unknown profile option");
    var cert = certificate(Path.of(Client.required(options, "client-cert")));
    var server = certificate(Path.of(Client.required(options, "server-cert")));
    byte[] keyBytes = bounded(Path.of(Client.required(options, "client-key")));
    String keyText = new String(keyBytes, java.nio.charset.StandardCharsets.US_ASCII);
    if (keyText.contains("-----BEGIN"))
      keyBytes = Base64.getMimeDecoder().decode(keyText.replace("-----BEGIN PRIVATE KEY-----", "")
              .replace("-----END PRIVATE KEY-----", ""));
    PrivateKey key =
        KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
    byte[] nonce = new byte[32];
    new SecureRandom().nextBytes(nonce);
    Signature signature = Signature.getInstance("SHA256withRSA");
    signature.initSign(key);
    signature.update(nonce);
    byte[] signed = signature.sign();
    signature.initVerify(cert.getPublicKey());
    signature.update(nonce);
    if (!signature.verify(signed))
      throw new IllegalArgumentException("Client certificate/key mismatch");
    String uniqueId = new String(bounded(Path.of(Client.required(options, "client-id-file"))),
        java.nio.charset.StandardCharsets.UTF_8)
                          .trim();
    Api.text(uniqueId);
    String host = Client.required(options, "host"), title = Client.required(options, "title"),
           serverId = Client.required(options, "server-id");
    Api.text(host);
    Api.text(title);
    Api.text(serverId);
    int port = Integer.parseInt(options.getOrDefault("port", "47989")),
        appId = Integer.parseInt(Client.required(options, "app-id"));
    if (port < 1 || port > 65535 || appId < 1)
      throw new IllegalArgumentException("Invalid host/app identity");
    String profile = "[General]\ncertificate=" + bytes(pem("CERTIFICATE", cert.getEncoded()))
        + "\nkey=" + bytes(pem("PRIVATE KEY", key.getEncoded())) + "\nuniqueid=" + value(uniqueId)
        + ("\nquitAppAfter=false\nhdr=false\nvsync=true\nframepacing=true\n\n[hosts]\nsize="
           + "1\n1\\hostname=")
        + value(host) + "\n1\\uuid=" + value(serverId) + "\n1\\customname=true\n1\\manualaddress="
        + value(host) + "\n1\\manualport=" + port + "\n1\\localport=" + port + "\n1\\remoteport="
        + port + "\n1\\srvcert=" + bytes(pem("CERTIFICATE", server.getEncoded()))
        + "\n1\\apps\\size=1\n1\\apps\\1\\id=" + appId + "\n1\\apps\\1\\name=" + value(title)
        + "\n1\\apps\\1\\hdr=false\n";
    Path output = Path.of(Client.required(options, "output")).toAbsolutePath();
    Files.createDirectories(output.getParent(),
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    if (Files.getPosixFilePermissions(output.getParent())
            .stream()
            .anyMatch(p -> p.name().startsWith("GROUP_") || p.name().startsWith("OTHERS_")))
      throw new IllegalArgumentException("Output parent must be owner-private");
    Files.createFile(
        output, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    Files.writeString(output, profile, StandardOpenOption.TRUNCATE_EXISTING);
  }
  private static byte[] bounded(Path file) throws Exception {
    if (!Files.isRegularFile(file) || Files.size(file) > 1024 * 1024)
      throw new IllegalArgumentException("Invalid identity file");
    return Files.readAllBytes(file);
  }
  private static X509Certificate certificate(Path file) throws Exception {
    return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(
        new java.io.ByteArrayInputStream(bounded(file)));
  }
  private static String pem(String name, byte[] bytes) {
    return "-----BEGIN " + name + "-----\n"
        + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(bytes) + "\n-----END " + name
        + "-----\n";
  }
  private static String bytes(String text) {
    return "@ByteArray(" + text.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n") + ")";
  }
  static String value(String text) {
    return text.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n");
  }
}
