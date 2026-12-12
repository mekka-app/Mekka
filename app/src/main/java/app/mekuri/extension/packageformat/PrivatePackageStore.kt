package app.mekuri.extension.packageformat

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.PublicKey

// KMK -->
/**
 * Experimental storage primitive; not wired into the extension installer or updater.
 * [directory] must be owned by the host app. Trust in [trustedKey] is the caller's responsibility.
 * Existing in-process extensions share the host UID and can still modify this directory.
 */
internal class PrivatePackageStore(private val directory: File) {
    init {
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create package directory" }
    }

    /** Reverify the stored archive on every load. Missing packages return null; corruption fails closed. */
    fun load(id: String, trustedKey: PublicKey): SignedExtensionPackage.Verified? = locked(id) { packageFile ->
        if (!packageFile.exists()) {
            null
        } else {
            SignedExtensionPackage.verify(packageFile, id, trustedKey)
        }
    }

    /**
     * Commit the exact verified bytes with an atomic same-directory rename. A bad update leaves the
     * previous package intact. The caller supplies a previously trusted key, not one from the package.
     */
    fun install(file: File, id: String, trustedKey: PublicKey): SignedExtensionPackage.Manifest {
        require(SignedExtensionPackage.isValidId(id)) { "Invalid package ID" }
        val archive = SignedExtensionPackage.readArchive(file)
        val candidate = SignedExtensionPackage.verify(archive, id, trustedKey)
        return locked(id) { packageFile ->
            if (packageFile.exists()) {
                // Rechecking the previous package with this key prevents a silent signer change.
                val previous = SignedExtensionPackage.verify(packageFile, id, trustedKey)
                require(candidate.manifest.version > previous.manifest.version) { "Package version must increase" }
            }
            val temporary = Files.createTempFile(directory.toPath(), ".$id-", ".tmp").toFile()
            try {
                FileOutputStream(temporary).use { output ->
                    output.write(archive)
                    output.fd.sync()
                }
                Files.move(
                    temporary.toPath(),
                    packageFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } finally {
                temporary.delete()
            }
            candidate.manifest
        }
    }

    private fun <T> locked(id: String, action: (File) -> T): T {
        require(SignedExtensionPackage.isValidId(id)) { "Invalid package ID" }
        // JVM file locks throw on overlap rather than wait for threads in the same process.
        return synchronized(processLock) {
            FileOutputStream(File(directory, ".$id.lock"), true).channel.use { channel ->
                channel.lock().use { action(File(directory, "$id.mext")) }
            }
        }
    }

    private companion object {
        val processLock = Any()
    }
}
// KMK <--
