package app.mekuri.sandbox;

import android.os.ParcelFileDescriptor;
import app.mekuri.sandbox.IExtensionNetwork;

/** Internal experimental IPC; never bind a second extension to the same process. */
interface IExtensionProcess {
    int getProcessUid();
    String invoke(in ParcelFileDescriptor dex, String request, IExtensionNetwork network);
}
