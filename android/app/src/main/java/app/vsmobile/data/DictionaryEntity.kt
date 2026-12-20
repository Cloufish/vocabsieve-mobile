package app.vsmobile.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "dictionaries", indices = [Index(value = ["name"], unique = true)])
data class DictionaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val format: String,
    val entryCount: Int,
    val importedAt: Long,
    /** False while importing; incomplete rows are never offered as sources and are cleaned at app start. */
    val complete: Boolean,
    /** Language of the profile it was imported for; null for dictionaries from before 0.10.6 (shown in every profile). */
    val lang: String? = null,
)

@Entity(
    tableName = "dict_entries",
    indices = [Index("dictId", "key")],
    foreignKeys = [ForeignKey(entity = DictionaryEntity::class, parentColumns = ["id"], childColumns = ["dictId"], onDelete = ForeignKey.CASCADE)],
)
data class DictEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dictId: Long,
    /** `headword.trim().lowercase(Locale.ROOT)`. */
    val key: String,
    val headword: String,
    val html: String,
)
