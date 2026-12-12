package app.mekuri.isolation;

import android.os.Process;
import java.io.FileInputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Compiled only into the test APK, then loaded as foreign dex in the probe process. */
public final class UntrustedDexFixture {
    public static String run(String path, int port) {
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
        return "fixture:" + Process.myUid() + ":" + read + ":" + connected;
    }
}
