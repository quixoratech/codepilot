package com.codepilot.ai.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY lastOpenedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getById(id: String): ProjectEntity?

    @Upsert
    suspend fun upsert(project: ProjectEntity)

    @Delete
    suspend fun delete(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChatSessionDao {
    // Explicit NULL handling: in SQL, `projectId = NULL` never matches, so a
    // plain equality query would hide project-less sessions entirely.
    @Query(
        """
        SELECT * FROM chat_sessions
        WHERE (:projectId IS NULL AND projectId IS NULL) OR projectId = :projectId
        ORDER BY updatedAt DESC
        """
    )
    fun observeForProject(projectId: String?): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions WHERE id = :id")
    suspend fun getById(id: String): ChatSessionEntity?

    @Upsert
    suspend fun upsert(session: ChatSessionEntity)

    @Query("DELETE FROM chat_sessions WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    fun observeForSession(sessionId: String): Flow<List<ChatMessageEntity>>

    /** Latest [limit] messages, ascending — Phase 4 pagination for long chats. */
    @Query(
        "SELECT * FROM (SELECT * FROM chat_messages WHERE sessionId = :sessionId " +
            "ORDER BY createdAt DESC LIMIT :limit) ORDER BY createdAt ASC"
    )
    fun observeRecentForSession(sessionId: String, limit: Int): Flow<List<ChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String)
}

@Dao
interface AgentProfileDao {
    @Query("SELECT * FROM agent_profiles ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<AgentProfileEntity>>

    @Upsert
    suspend fun upsert(profile: AgentProfileEntity)

    @Query("SELECT COUNT(*) FROM agent_profiles")
    suspend fun count(): Int
}

@Dao
interface EditorTabDao {
    @Query("SELECT * FROM editor_tabs WHERE projectId = :projectId ORDER BY lastOpenedAt ASC")
    fun observeForProject(projectId: String): Flow<List<EditorTabEntity>>

    @Upsert
    suspend fun upsert(tab: EditorTabEntity)

    @Query("DELETE FROM editor_tabs WHERE projectId = :projectId AND relativePath = :relativePath")
    suspend fun delete(projectId: String, relativePath: String)

    @Query("DELETE FROM editor_tabs WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: String)
}

@Dao
interface McpServerDao {
    @Query("SELECT * FROM mcp_servers ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<McpServerEntity>>

    @Query("SELECT * FROM mcp_servers WHERE id = :id")
    suspend fun getById(id: String): McpServerEntity?

    @Upsert
    suspend fun upsert(server: McpServerEntity)

    @Query("DELETE FROM mcp_servers WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AgentRunDao {
    @Query("SELECT * FROM agent_runs ORDER BY startedAt DESC LIMIT 50")
    fun observeRecent(): Flow<List<AgentRunEntity>>

    @Query("SELECT * FROM agent_runs WHERE status = 'RUNNING'")
    suspend fun runningRuns(): List<AgentRunEntity>

    @Query("SELECT * FROM agent_runs WHERE id = :id")
    suspend fun getById(id: String): AgentRunEntity?

    @Upsert
    suspend fun upsert(run: AgentRunEntity)
}
