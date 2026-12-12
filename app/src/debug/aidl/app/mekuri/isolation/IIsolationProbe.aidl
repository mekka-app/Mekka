package app.mekuri.isolation;

// Debug-only security probe. This is not an extension execution API.
interface IIsolationProbe {
    int getProcessUid();
    boolean hasInternetPermission();
    boolean canReadPath(String path);
    boolean canConnectLoopback(int port);
}
