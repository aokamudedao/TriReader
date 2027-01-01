package com.triread.app.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_details")
data class CachedDetailEntity(
    @PrimaryKey val cacheKey: String,
    val payload: String,
    val fetchedAt: Long,
)

@Entity(tableName = "cached_chapters")
data class CachedChapterEntity(
    @PrimaryKey val cacheKey: String,
    val payload: String,
    val fetchedAt: Long,
)

@Entity(tableName = "shelf_books")
data class ShelfBookEntity(
    @PrimaryKey val canonical: String,
    val source: String,
    val bookId: String,
    val provider: String?,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val chapterCount: Int?,
    val addedAt: Long,
    val lastReadAt: Long?,
    val lastChapterId: String?,
    val lastChapterTitle: String?,
    val lastChapterIndex: Int,
    val lastBlockIndex: Int,
)

@Entity(tableName = "bookmarks", indices = [Index("canonical")])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val canonical: String,
    val chapterId: String,
    val chapterTitle: String,
    val chapterIndex: Int,
    val blockIndex: Int,
    val preview: String,
    val createdAt: Long,
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val canonical: String,
    val source: String,
    val bookId: String,
    val provider: String?,
    val title: String,
    val total: Int,
    val done: Int,
    val failed: Int,
    val status: String,
    val updatedAt: Long,
)

@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_details WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getDetail(cacheKey: String): CachedDetailEntity?

    @Upsert
    suspend fun putDetail(entity: CachedDetailEntity)

    @Query("DELETE FROM cached_details WHERE cacheKey = :cacheKey")
    suspend fun deleteDetail(cacheKey: String)

    @Query("SELECT * FROM cached_chapters WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getChapter(cacheKey: String): CachedChapterEntity?

    @Upsert
    suspend fun putChapter(entity: CachedChapterEntity)

    @Query("DELETE FROM cached_chapters WHERE cacheKey = :cacheKey")
    suspend fun deleteChapter(cacheKey: String)

    @Query("SELECT COUNT(*) FROM cached_chapters")
    suspend fun chapterCount(): Int

    @Query("SELECT COUNT(*) FROM cached_chapters WHERE cacheKey LIKE :prefix || '%' ESCAPE '\\'")
    suspend fun chapterCountByPrefix(prefix: String): Int

    @Query("DELETE FROM cached_chapters WHERE cacheKey LIKE :prefix || '%' ESCAPE '\\'")
    suspend fun deleteChaptersByPrefix(prefix: String)

    @Query("SELECT COALESCE(SUM(LENGTH(CAST(payload AS BLOB))), 0) FROM cached_chapters")
    suspend fun chapterPayloadBytes(): Long

    @Query("SELECT COALESCE(SUM(LENGTH(CAST(payload AS BLOB))), 0) FROM cached_details")
    suspend fun detailPayloadBytes(): Long

    @Query("SELECT COUNT(*) FROM cached_details")
    suspend fun detailCount(): Int

    @Query("DELETE FROM cached_chapters")
    suspend fun clearChapters()

    @Query("DELETE FROM cached_details")
    suspend fun clearDetails()
}

@Dao
interface ShelfDao {
    @Query("SELECT * FROM shelf_books ORDER BY CASE WHEN lastReadAt IS NULL THEN 1 ELSE 0 END, lastReadAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<ShelfBookEntity>>

    @Query("SELECT * FROM shelf_books WHERE canonical = :canonical LIMIT 1")
    fun observe(canonical: String): Flow<ShelfBookEntity?>

    @Query("SELECT * FROM shelf_books WHERE canonical = :canonical LIMIT 1")
    suspend fun get(canonical: String): ShelfBookEntity?

    @Upsert
    suspend fun upsert(book: ShelfBookEntity)

    @Query("DELETE FROM shelf_books WHERE canonical = :canonical")
    suspend fun delete(canonical: String)

    @Query("UPDATE shelf_books SET title = :title, author = :author, coverUrl = :coverUrl, chapterCount = :chapterCount WHERE canonical = :canonical")
    suspend fun syncMeta(canonical: String, title: String, author: String, coverUrl: String?, chapterCount: Int?)

    @Query("UPDATE shelf_books SET lastChapterId = :chapterId, lastChapterTitle = :chapterTitle, lastChapterIndex = :chapterIndex, lastBlockIndex = :blockIndex, lastReadAt = :readAt WHERE canonical = :canonical")
    suspend fun updateProgress(
        canonical: String,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int,
        blockIndex: Int,
        readAt: Long,
    )

    @Query("SELECT COUNT(*) FROM shelf_books")
    suspend fun count(): Int
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE canonical = :canonical ORDER BY chapterIndex ASC, blockIndex ASC, createdAt DESC")
    fun observeByBook(canonical: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE canonical = :canonical ORDER BY chapterIndex ASC, blockIndex ASC, createdAt DESC")
    suspend fun listByBook(canonical: String): List<BookmarkEntity>

    @Query("SELECT COUNT(*) FROM bookmarks WHERE canonical = :canonical AND chapterId = :chapterId AND blockIndex = :blockIndex")
    suspend fun countAt(canonical: String, chapterId: String, blockIndex: Int): Int

    @Insert
    suspend fun insert(entity: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM bookmarks WHERE canonical = :canonical")
    suspend fun deleteByBook(canonical: String)

    @Query("SELECT COUNT(*) FROM bookmarks")
    suspend fun count(): Int

    @Query("DELETE FROM bookmarks")
    suspend fun clear()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE canonical = :canonical LIMIT 1")
    fun observe(canonical: String): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE canonical = :canonical LIMIT 1")
    suspend fun get(canonical: String): DownloadEntity?

    @Query("SELECT * FROM downloads")
    suspend fun list(): List<DownloadEntity>

    @Upsert
    suspend fun upsert(entity: DownloadEntity)

    @Query("DELETE FROM downloads WHERE canonical = :canonical")
    suspend fun delete(canonical: String)

    @Query("DELETE FROM downloads")
    suspend fun clear()
}

@Database(
    entities = [
        CachedDetailEntity::class,
        CachedChapterEntity::class,
        ShelfBookEntity::class,
        BookmarkEntity::class,
        DownloadEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class TriReaderDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao

    abstract fun shelfDao(): ShelfDao

    abstract fun bookmarkDao(): BookmarkDao

    abstract fun downloadDao(): DownloadDao

    companion object {
        /** v1 had only cached_details and cached_chapters. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `shelf_books` (
                        `canonical` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `provider` TEXT,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `coverUrl` TEXT,
                        `chapterCount` INTEGER,
                        `addedAt` INTEGER NOT NULL,
                        `lastReadAt` INTEGER,
                        `lastChapterId` TEXT,
                        `lastChapterTitle` TEXT,
                        `lastChapterIndex` INTEGER NOT NULL,
                        `lastBlockIndex` INTEGER NOT NULL,
                        PRIMARY KEY(`canonical`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** v3 adds bookmarks and offline download records; existing shelf/cache data is preserved. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bookmarks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `canonical` TEXT NOT NULL,
                        `chapterId` TEXT NOT NULL,
                        `chapterTitle` TEXT NOT NULL,
                        `chapterIndex` INTEGER NOT NULL,
                        `blockIndex` INTEGER NOT NULL,
                        `preview` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmarks_canonical` ON `bookmarks` (`canonical`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloads` (
                        `canonical` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `provider` TEXT,
                        `title` TEXT NOT NULL,
                        `total` INTEGER NOT NULL,
                        `done` INTEGER NOT NULL,
                        `failed` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`canonical`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
    }
}
