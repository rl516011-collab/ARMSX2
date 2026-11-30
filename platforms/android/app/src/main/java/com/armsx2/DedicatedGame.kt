package com.armsx2

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Shinobido: modo "jogo dedicado".
 *
 * O app guarda UM arquivo de jogo (ISO/CHD escolhido pelo usuário uma vez) e todo
 * toque no ícone abre direto nele, usando o mesmo caminho de boot externo que o
 * ARMSX2 já usa para frontends (ACTION_VIEW + extra "path", ver HomeShortcuts).
 * O atalho "Trocar jogo" (toque longo no ícone) limpa a escolha.
 */
object DedicatedGame {
    const val ACTION_CHANGE_GAME = "com.port.shinobido.CHANGE_GAME"
    private const val PREFS = "DedicatedGame"
    private const val KEY_URI = "gameUri"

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
}
