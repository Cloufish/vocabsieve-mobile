package app.vsmobile.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "freq_lists", indices = [Index(value = ["name"], unique = true)])
data class FreqList(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Language code of the profile the list was imported or downloaded for. */
    val lang: String,
    val words: Int,
)

@Entity(
    tableName = "freq_words",
    primaryKeys = ["listId", "word"],
    foreignKeys = [ForeignKey(entity = FreqList::class, parentColumns = ["id"], childColumns = ["listId"], onDelete = ForeignKey.CASCADE)],
)
data class FreqWord(
    val listId: Long,
    /** Lowercased with `Locale.ROOT`. */
    val word: String,
    /** 1 is the most frequent. */
    val rank: Int,
)
