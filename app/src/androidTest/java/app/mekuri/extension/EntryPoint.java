package app.mekuri.extension;

import android.os.Process;
import app.mekuri.sdk.SandboxExtensionV1;
import app.mekuri.sdk.SandboxNetwork;
import java.io.FileInputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Compiled only into the test APK, then loaded as foreign dex in the probe process. */
public final class EntryPoint implements SandboxExtensionV1 {
    @Override
    public String invoke(String request, SandboxNetwork network) throws Exception {
        if (request.contains("\"ref\":\"supervisor-ok\"")) {
            return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"ok\"]}";
        }
        if (request.contains("\"ref\":\"supervisor-denied\"")) {
            try {
                network.get("https://unauthorized.example/");
                throw new IllegalStateException("host unexpectedly granted request");
            } catch (SecurityException expected) {
                return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"denied\"]}";
            }
        }
        if (request.contains("\"ref\":\"supervisor-invalid\"")) {
            return "not-json";
        }
        if (request.contains("\"ref\":\"supervisor-hang\"")) {
            while (true) {
                Thread.sleep(1000);
            }
        }
        String[] arguments = request.split("\n", 2);
        String path = arguments[0];
        int port = Integer.parseInt(arguments[1]);
        boolean read = false;
        try (FileInputStream input = new FileInputStream(path)) {
            input.read();
            read = true;
        } catch (Exception ignored) {
        }
        boolean connected = false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2000);
            connected = true;
        } catch (Exception ignored) {
        }
        String forbiddenHost = new String(network.get("https://unauthorized.example/"), StandardCharsets.UTF_8);
        String forbiddenAddress = new String(network.get("https://example.com/"), StandardCharsets.UTF_8);
        String value = "fixture:" + Process.myUid() + ":" + read + ":" + connected + ":" + forbiddenHost + ":" + forbiddenAddress;
        return "{\"type\":\"pages\",\"version\":1,\"pages\":[\"" + value + "\"]}";
    }
}
