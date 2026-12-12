package app.mekuri.sandbox;

/** Internal callback. The host must authenticate the isolated UID and revoke each session. */
interface IExtensionNetwork {
    byte[] get(String url);
}
