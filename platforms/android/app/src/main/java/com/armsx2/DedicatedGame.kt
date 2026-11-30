package com.armsx2

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.armsx2.runtime.MainActivityRuntime
import java.io.File

/**
 * Shinobido: modo "jogo dedicado".
 *
 * Na primeira vez o usuário escolhe UMA pasta do celular com a ISO do jogo e a BIOS do PS2.
 * O app copia a BIOS para a pasta interna de onde o core boota (a mesma que o assistente do
 * ARMSX2 usa) e guarda a ISO. Com BIOS no lugar e um jogo sendo aberto, o ARMSX2 já pula o
 * assistente sozinho (MainActivityRuntime.adoptPreparedSetup), então o jogo abre direto.
 * Depois disso todo toque no ícone abre o jogo pelo boot externo do ARMSX2
 * (ACTION_VIEW + extra "path", o mesmo dos atalhos de jogo em HomeShortcuts).
 * O atalho "Trocar jogo" (toque longo no ícone) pede a pasta de novo.
 */
object DedicatedGame {
    const val ACTION_CHANGE_GAME = "com.port.shinobido.CHANGE_GAME"
    private const val PREFS = "DedicatedGame"
    private const val KEY_URI = "gameUri"

    /** Extensões de jogo que o core abre. */
    private val GAME_EXT = setOf("iso", "chd", "cso", "zso", "gz", "bin", "img", "mdf", "nrg")
    /** Tamanho de uma BIOS de PS2 (4 MiB). */
    private const val BIOS_SIZE = 4L * 1024 * 1024
    /** Arquivos de configuração que acompanham a BIOS (NVRAM / mechacon). */
    private val BIOS_SIBLING_EXT = setOf("nvm", "mec")

    fun get(ctx: Context): Uri? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_URI, null)?.let(Uri::parse)

    fun set(ctx: Context, uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_URI, uri.toString()).apply()
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_URI).apply()
    }

    fun readable(ctx: Context, uri: Uri): Boolean = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { true } ?: false
    }.getOrDefault(false)

    /** Transforma o intent de abertura normal num pedido de boot do jogo salvo. */
    fun bootIntent(base: Intent?, uri: Uri): Intent = Intent(base ?: Intent()).apply {
        action = Intent.ACTION_VIEW
        data = uri
        putExtra("path", uri.toString())
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** True para um toque comum no ícone (sem arquivo vindo de outro app). */
    fun isPlainLaunch(intent: Intent?): Boolean =
        intent == null || ((intent.action == null || intent.action == Intent.ACTION_MAIN) && intent.data == null)

    /** Já existe alguma BIOS na pasta interna do core? */
    fun hasBios(ctx: Context): Boolean =
        MainActivityRuntime.internalBiosDir(ctx).listFiles()?.any { it.isFile && it.length() == BIOS_SIZE } == true

    data class FolderResult(val game: Uri?, val gameName: String?, val biosImported: Int)

    /**
     * Lê a pasta escolhida: guarda o maior arquivo de jogo e copia toda BIOS de 4 MiB (com os
     * .nvm/.mec de mesmo nome) para a pasta interna de BIOS. Rode fora da thread principal.
     * A validação de verdade da BIOS fica com o core (adoptPreparedSetup / assistente).
     */
    fun importFolder(ctx: Context, tree: Uri): FolderResult {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val files = DocumentFile.fromTreeUri(ctx, tree)?.listFiles()?.filter { it.isFile }.orEmpty()
        fun ext(f: DocumentFile) = f.name.orEmpty().substringAfterLast('.', "").lowercase()

        val biosFiles = files.filter { it.length() == BIOS_SIZE && ext(it) != "nvm" && ext(it) != "mec" }
        val game = files
            .filter { it !in biosFiles && ext(it) in GAME_EXT && it.length() > 32L * 1024 * 1024 }
            .maxByOrNull { it.length() }

        var copied = 0
        if (biosFiles.isNotEmpty()) {
            val dir = MainActivityRuntime.internalBiosDir(ctx).apply { mkdirs() }
            val stems = biosFiles.mapNotNull { it.name?.substringBeforeLast('.')?.lowercase() }.toSet()
            val toCopy = biosFiles + files.filter {
                ext(it) in BIOS_SIBLING_EXT && (it.name?.substringBeforeLast('.')?.lowercase() ?: "") in stems
            }
            var firstBios: File? = null
            for (f in toCopy) {
                val safe = f.name.orEmpty().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "bios.bin" }
                val target = File(dir, safe)
                val ok = runCatching {
                    ctx.contentResolver.openInputStream(f.uri)?.use { input ->
                        target.outputStream().use(input::copyTo)
                    } != null
                }.getOrDefault(false)
                if (ok && f in biosFiles) {
                    copied++
                    if (firstBios == null) firstBios = target
                }
            }
            // O mesmo registro que o assistente grava ao escolher a BIOS.
            firstBios?.let {
                ctx.getSharedPreferences("ARMSX2", Context.MODE_PRIVATE).edit()
                    .putString("bios", it.absolutePath).remove("biosDir").apply()
            }
        }
        if (game != null) set(ctx, game.uri)
        return FolderResult(game?.uri, game?.name, copied)
    }
}
