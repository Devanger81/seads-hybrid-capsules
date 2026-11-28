package org.seads.capsules.core

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

/**
 * Local atomic vault persistence on the Android device (`filesDir/seads_vault_v1.json`).
 */
class CapsuleVaultStorage(private val context: Context) {
  private val vaultFile: File
    get() = File(context.filesDir, "seads_vault_v1.json")

  suspend fun loadOrSeedVault(): List<SeadCapsule> = withContext(Dispatchers.IO) {
    if (vaultFile.exists()) {
      runCatching {
        val raw = vaultFile.readText(Charsets.UTF_8)
        val parsed = SeadCapsuleEngine.json.decodeFromString<List<SeadCapsule>>(raw)
        if (parsed.isNotEmpty()) return@withContext parsed
      }
    }
    val seeded = SampleCapsules.buildAll()
    saveVault(seeded)
    seeded
  }

  suspend fun saveVault(capsules: List<SeadCapsule>) = withContext(Dispatchers.IO) {
    val tmp = File(context.filesDir, "seads_vault_v1.json.tmp")
    tmp.writeText(SeadCapsuleEngine.prettyJson.encodeToString(capsules), Charsets.UTF_8)
    if (!tmp.renameTo(vaultFile)) {
      tmp.copyTo(vaultFile, overwrite = true)
      tmp.delete()
    }
  }
}
