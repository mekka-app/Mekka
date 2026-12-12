package app.mekuri.isolation;

import android.os.ParcelFileDescriptor;
import app.mekuri.isolation.INetworkProbe;

// Debug-only security probe. This is not an extension execution API.
interface IIsolationProbe {
    int getProcessUid();
    boolean hasInternetPermission();
    boolean canReadPath(String path);
    boolean canConnectLoopback(int port);
    String executeTestDex(in ParcelFileDescriptor dexFd, String path, int port, INetworkProbe network);
}
