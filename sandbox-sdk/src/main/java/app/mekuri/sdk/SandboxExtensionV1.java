package app.mekuri.sdk;

/**
 * Experimental data-only interface executed in an Android isolated process.
 * This interface is not compatible with existing APK extensions.
 * The request and response protocol is not finalized; do not publish extensions against it yet.
 */
public interface SandboxExtensionV1 {
    String invoke(String request, SandboxNetwork network) throws Exception;
}
