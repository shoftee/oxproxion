package io.github.stardomains3.oxproxion

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_sessions")
data class ChatSession(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val modelUsed: String,
    /** Last time the chat's content changed; the list is ordered by it. */
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    /** This chat's [ChatSettings] as JSON; null for chats saved before settings were per chat. */
    val settings: String? = null,
    /** Started by the digital assistant; listed apart from the other chats. */
    @ColumnInfo(defaultValue = "0") val assistant: Boolean = false
)
