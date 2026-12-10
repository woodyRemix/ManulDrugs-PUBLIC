package me.manulcraft.manuldrugs.util

/**
 * Чисто косметика для красивого старта плагина.
 */
object Ascii {

    fun banner(name: String, version: String): List<String> = listOf(
        "&8+--------------------------------------+",
        "&8| &b&l${padRight(name, 28)} &8|",
        "&8| &7version: &f${padRight(version, 20)} &8|",
        "&8+--------------------------------------+"
    )

    private fun padRight(s: String, len: Int): String {
        val raw = s.take(len)
        return raw + " ".repeat((len - raw.length).coerceAtLeast(0))
    }
}
