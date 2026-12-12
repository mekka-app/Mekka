package app.mekuri.sdk;

import java.io.IOException;

/** Experimental, host-brokered network access; implementation and grants are supplied by the host. */
public interface SandboxNetwork {
    byte[] get(String url) throws IOException;
}
