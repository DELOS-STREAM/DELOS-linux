// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.nvstream.http;

import org.xmlpull.v1.XmlPullParserException;
import java.io.IOException;
import java.security.cert.X509Certificate;

/** Platform-neutral transport boundary for DELOS's shared GameStream pairing protocol. */
public interface PairingTransport {
    int getServerMajorVersion(String serverInfo) throws XmlPullParserException, IOException;
    String extractXmlString(String response, String tag, boolean required) throws XmlPullParserException, IOException;
    void setServerCert(X509Certificate certificate);
    String executePairingCommand(String arguments, boolean enableReadTimeout) throws IOException;
    String executePairingChallenge() throws IOException;
    void unpair() throws IOException;
}
