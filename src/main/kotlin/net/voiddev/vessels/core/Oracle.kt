package net.voiddev.vessels.core

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared (client + server) state of "The Oracle" mode: who is currently in it, and the name shown for them.
 * The server owns the truth; clients get it through OracleSyncPayload. The mixins read this.
 */
object Oracle {
    val active: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    @Volatile var nameText: String = "§ksss§r The Oracal §ksss"
    @Volatile private var cachedFor: String? = null
    @Volatile private var cached: Component = Component.empty()

    @JvmStatic fun isActive(id: UUID): Boolean = active.contains(id)

    /** Set only while a death message is being made: the invisible killer whose name must show scrambled. */
    @Volatile private var hiddenKiller: UUID? = null
    @JvmStatic fun hideKiller(id: UUID?) { hiddenKiller = id }
    @JvmStatic fun isHiddenKiller(id: UUID): Boolean = hiddenKiller == id

    @JvmStatic fun name(): Component {
        val text = nameText
        if (cachedFor != text) { cached = parse(text); cachedFor = text }
        return cached.copy()
    }

    /** Legacy colour codes: § or & followed by 0-9 a-f (colours), k l m n o (styles), r (reset). */
    fun parse(text: String): Component {
        val out = Component.empty()
        var style = Style.EMPTY
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) { out.append(Component.literal(buf.toString()).withStyle(style)); buf.setLength(0) }
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if ((c == '§' || c == '&') && i + 1 < text.length) {
                val fmt = ChatFormatting.getByCode(text[i + 1].lowercaseChar())
                if (fmt != null) {
                    flush()
                    style = if (fmt == ChatFormatting.RESET) Style.EMPTY else style.applyFormat(fmt)
                    i += 2
                    continue
                }
            }
            buf.append(c)
            i++
        }
        flush()
        return out
    }

    /** Replaces the real account names in [msg] with the Oracle name (join/leave lines, deaths, advancements, /msg ...). */
    @JvmStatic fun scrub(msg: Component, names: Collection<String>): Component {
        if (names.isEmpty()) return msg
        val regex = Regex("(?<![A-Za-z0-9_])(" + names.joinToString("|") { Regex.escape(it) } + ")(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE)
        if (!regex.containsMatchIn(msg.string)) return msg
        val out = Component.empty()
        msg.visit({ style, text ->
            var last = 0
            for (m in regex.findAll(text)) {
                if (m.range.first > last) out.append(Component.literal(text.substring(last, m.range.first)).withStyle(style))
                out.append(name())
                last = m.range.last + 1
            }
            if (last < text.length) out.append(Component.literal(text.substring(last)).withStyle(style))
            java.util.Optional.empty<Unit>()
        }, Style.EMPTY)
        return out
    }
}
