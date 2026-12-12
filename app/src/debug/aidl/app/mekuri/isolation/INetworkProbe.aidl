package app.mekuri.isolation;

// Debug-only callback; real broker authorization and session lifecycle are not implemented.
interface INetworkProbe {
    byte[] get(String url);
}
