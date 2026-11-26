package it.backlog.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Un gioco salvato sul telefono: il gioco intero in JSON (stesso formato del backup) più qualche colonna utile. */
@Entity(tableName = "giochi")
data class GameRow(
    @PrimaryKey val id: String,
    val titolo: String,
    val json: String,
    val modificato: Long,
)

@Dao
interface GameDao {
    @Query("SELECT * FROM giochi")
    fun all(): Flow<List<GameRow>>

    @Query("SELECT * FROM giochi")
    suspend fun allNow(): List<GameRow>

    @Query("SELECT * FROM giochi WHERE id = :id")
    suspend fun get(id: String): GameRow?

    @Upsert
    suspend fun upsert(row: GameRow)

    @Upsert
    suspend fun upsertAll(rows: List<GameRow>)

    @Query("DELETE FROM giochi WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM giochi")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(rows: List<GameRow>) { deleteAll(); upsertAll(rows) }
}

@Database(entities = [GameRow::class], version = 1, exportSchema = false)
abstract class BacklogDb : RoomDatabase() {
    abstract fun games(): GameDao

    companion object {
        fun create(ctx: Context): BacklogDb = Room.databaseBuilder(ctx, BacklogDb::class.java, "backlog.db").build()
    }
}
