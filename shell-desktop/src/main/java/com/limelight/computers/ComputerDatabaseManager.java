package com.limelight.computers;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import com.limelight.LimeLog;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.shell.platform.Context;
import com.limelight.utils.OwnerOnlyFiles;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/computers/ComputerDatabaseManager.java: the same rows (UUID,
 * ComputerName, Addresses as JSON, MacAddress, ServerCert as DER) and the same checks, kept in the owner-only JSON file
 * databases/computers4.json instead of Android's SQLite database. Every change is written at once.
 */
public class ComputerDatabaseManager {
    private static final String COMPUTER_DB_NAME = "computers4.json";
    private static final String COMPUTER_UUID_COLUMN_NAME = "UUID";
    private static final String COMPUTER_NAME_COLUMN_NAME = "ComputerName";
    private static final String ADDRESSES_COLUMN_NAME = "Addresses";
    private interface AddressFields {
        String LOCAL = "local";
        String REMOTE = "remote";
        String MANUAL = "manual";
        String IPv6 = "ipv6";

        String ADDRESS = "address";
        String PORT = "port";
    }

    private static final String MAC_ADDRESS_COLUMN_NAME = "MacAddress";
    private static final String SERVER_CERT_COLUMN_NAME = "ServerCert";

    private final File file;
    /** The rows by UUID, in the order they were first stored. */
    private final Map<String, JSONObject> rows = new LinkedHashMap<>();

    public ComputerDatabaseManager(Context c) {
        file = new File(new File(c.getDataDir(), "databases"), COMPUTER_DB_NAME);
        load();
    }

    /** Nothing stays open: every change is already on disk. */
    public void close() {
    }

    private synchronized void load() {
        if (!file.isFile()) {
            return;
        }
        try {
            JSONArray computers = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)).getJSONArray("computers");
            for (int i = 0; i < computers.length(); i++) {
                JSONObject row = computers.getJSONObject(i);
                rows.put(row.getString(COMPUTER_UUID_COLUMN_NAME), row);
            }
        } catch (IOException | JSONException e) {
            // Like Android's unreadable database: start over
            LimeLog.warning("Stored PCs are unreadable; starting with none: " + e);
            rows.clear();
        }
    }

    private void save() {
        JSONObject json = new JSONObject();
        json.put("computers", new JSONArray(rows.values()));
        try {
            OwnerOnlyFiles.write(file, json.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            LimeLog.warning("Failed to store the PCs: " + e);
        }
    }

    public synchronized void deleteComputer(ComputerDetails details) {
        if (rows.remove(details.uuid) != null) {
            save();
        }
    }

    public static JSONObject tupleToJson(ComputerDetails.AddressTuple tuple) throws JSONException {
        if (tuple == null) {
            return null;
        }

        JSONObject json = new JSONObject();
        json.put(AddressFields.ADDRESS, tuple.address);
        json.put(AddressFields.PORT, tuple.port);

        return json;
    }

    public static ComputerDetails.AddressTuple tupleFromJson(JSONObject json, String name) throws JSONException {
        if (!json.has(name)) {
            return null;
        }

        JSONObject address = json.getJSONObject(name);
        return new ComputerDetails.AddressTuple(
                address.getString(AddressFields.ADDRESS), address.getInt(AddressFields.PORT));
    }

    public synchronized boolean updateComputer(ComputerDetails details) {
        JSONObject values = new JSONObject();
        values.put(COMPUTER_UUID_COLUMN_NAME, details.uuid);
        values.put(COMPUTER_NAME_COLUMN_NAME, details.name);

        JSONObject addresses = new JSONObject();
        addresses.put(AddressFields.LOCAL, tupleToJson(details.localAddress));
        addresses.put(AddressFields.REMOTE, tupleToJson(details.remoteAddress));
        addresses.put(AddressFields.MANUAL, tupleToJson(details.manualAddress));
        addresses.put(AddressFields.IPv6, tupleToJson(details.ipv6Address));
        values.put(ADDRESSES_COLUMN_NAME, addresses.toString());

        values.put(MAC_ADDRESS_COLUMN_NAME, details.macAddress);
        try {
            if (details.serverCert != null) {
                values.put(SERVER_CERT_COLUMN_NAME, Base64.getEncoder().encodeToString(details.serverCert.getEncoded()));
            }
        } catch (CertificateEncodingException e) {
            e.printStackTrace();
        }
        // The NOT NULL columns of Android's table
        if (details.uuid == null || details.name == null) {
            return false;
        }
        rows.put(details.uuid, values);
        save();
        return true;
    }

    private ComputerDetails getComputerFromRow(JSONObject c) {
        ComputerDetails details = new ComputerDetails();

        details.uuid = c.getString(COMPUTER_UUID_COLUMN_NAME);
        if (!com.limelight.utils.HostIds.isValidUuid(details.uuid)) {
            // The id names cache and artwork directories; a row that could leave them is not a PC
            LimeLog.warning("Ignoring a stored PC with an invalid id");
            return null;
        }
        details.name = c.getString(COMPUTER_NAME_COLUMN_NAME);
        JSONObject addresses = new JSONObject(c.getString(ADDRESSES_COLUMN_NAME));
        details.localAddress = tupleFromJson(addresses, AddressFields.LOCAL);
        details.remoteAddress = tupleFromJson(addresses, AddressFields.REMOTE);
        details.manualAddress = tupleFromJson(addresses, AddressFields.MANUAL);
        details.ipv6Address = tupleFromJson(addresses, AddressFields.IPv6);

        // External port is persisted in the remote address field
        if (details.remoteAddress != null) {
            details.externalPort = details.remoteAddress.port;
        }
        else {
            details.externalPort = NvHTTP.DEFAULT_HTTP_PORT;
        }

        details.macAddress = c.optString(MAC_ADDRESS_COLUMN_NAME, null);

        try {
            String derCertData = c.optString(SERVER_CERT_COLUMN_NAME, null);

            if (derCertData != null) {
                details.serverCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(Base64.getDecoder().decode(derCertData)));
            }
        } catch (CertificateException | IllegalArgumentException e) {
            e.printStackTrace();
        }

        // This signifies we don't have dynamic state (like pair state)
        details.state = ComputerDetails.State.UNKNOWN;

        return details;
    }

    public synchronized List<ComputerDetails> getAllComputers() {
        LinkedList<ComputerDetails> computerList = new LinkedList<>();
        for (JSONObject row : rows.values()) {
            ComputerDetails computer = getComputerFromRow(row);
            if (computer != null) {
                computerList.add(computer);
            }
        }
        return computerList;
    }

    /**
     * Get a computer by name
     * NOTE: It is perfectly valid for multiple computers to have the same name,
     * this function will only return the first one it finds.
     * Consider using getComputerByUUID instead.
     * @param name The name of the computer
     * @see ComputerDatabaseManager#getComputerByUUID(String) for alternative.
     * @return The computer details, or null if no computer with that name exists
     */
    public synchronized ComputerDetails getComputerByName(String name) {
        for (JSONObject row : rows.values()) {
            if (name.equals(row.getString(COMPUTER_NAME_COLUMN_NAME))) {
                return getComputerFromRow(row);
            }
        }
        return null;
    }

    /**
     * Get a computer by UUID
     * @param uuid The UUID of the computer
     * @see ComputerDatabaseManager#getComputerByName(String) for alternative.
     * @return The computer details, or null if no computer with that UUID exists
     */
    public synchronized ComputerDetails getComputerByUUID(String uuid) {
        JSONObject row = rows.get(uuid);
        return row == null ? null : getComputerFromRow(row);
    }
}
