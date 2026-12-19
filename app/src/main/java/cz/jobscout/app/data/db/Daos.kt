package cz.jobscout.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface JobListingDao {
    @Query("SELECT aiModelUsed, aiContributions FROM job_listings WHERE aiModelUsed != ''")
    fun observeAiProvenance(): Flow<List<AiProvenanceRow>>

    @Query("SELECT * FROM job_listings WHERE isHidden = 0 AND matchesFilters = 1 ORDER BY matchScore DESC, fetchedAt DESC")
    fun observeMatchingJobs(): Flow<List<JobListingEntity>>

    @Query("SELECT * FROM job_listings WHERE isHidden = 0 AND matchesFilters = 1 ORDER BY matchScore DESC, fetchedAt DESC")
    suspend fun getMatchingJobsSync(): List<JobListingEntity>

    @Query("SELECT * FROM job_listings WHERE isFavorite = 1 AND isHidden = 0 ORDER BY fetchedAt DESC")
    fun observeFavorites(): Flow<List<JobListingEntity>>

    @Query("SELECT j.* FROM job_listings j INNER JOIN job_applications a ON j.id = a.jobId WHERE j.isHidden = 0")
    fun observeProcessJobs(): Flow<List<JobListingEntity>>

    @Query("SELECT * FROM job_listings WHERE isFavorite = 1 AND isHidden = 0 ORDER BY fetchedAt DESC")
    suspend fun getFavoritesSync(): List<JobListingEntity>

    @Query("SELECT * FROM job_listings")
    suspend fun getAllSync(): List<JobListingEntity>

    @Query("SELECT * FROM job_listings WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): JobListingEntity?

    @Query("SELECT * FROM job_listings WHERE dedupGroupKey = :groupKey AND dedupGroupKey != ''")
    suspend fun getByDedupGroup(groupKey: String): List<JobListingEntity>

    @Query("SELECT COUNT(*) FROM job_listings WHERE isHidden = 0 AND matchesFilters = 1 AND isRead = 0")
    suspend fun countUnreadMatching(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<JobListingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: JobListingEntity)

    @Query("DELETE FROM job_listings WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("UPDATE job_listings SET isFavorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: String, fav: Boolean)

    @Query("UPDATE job_listings SET isFavorite = :fav WHERE dedupGroupKey = :groupKey AND dedupGroupKey != ''")
    suspend fun setFavoriteByGroup(groupKey: String, fav: Boolean)

    @Query("UPDATE job_listings SET isHidden = 1 WHERE id = :id")
    suspend fun hideJob(id: String)

    @Query("UPDATE job_listings SET isHidden = 1 WHERE dedupGroupKey = :groupKey AND dedupGroupKey != ''")
    suspend fun hideByGroup(groupKey: String)

    @Query("UPDATE job_listings SET isHidden = 0 WHERE id = :id")
    suspend fun unhideJob(id: String)

    @Query("UPDATE job_listings SET isHidden = 0 WHERE dedupGroupKey = :groupKey AND dedupGroupKey != ''")
    suspend fun unhideByGroup(groupKey: String)

    @Query("UPDATE job_listings SET isHidden = 1 WHERE LOWER(company) = LOWER(:company)")
    suspend fun hideByCompany(company: String)

    @Query("UPDATE job_listings SET userNote = :note WHERE id = :id")
    suspend fun updateNote(id: String, note: String)

    @Query("UPDATE job_listings SET userNote = :note WHERE dedupGroupKey = :groupKey AND dedupGroupKey != ''")
    suspend fun updateNoteByGroup(groupKey: String, note: String)

    @Query("UPDATE job_listings SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: String)

    @Query("UPDATE job_listings SET isRead = 1 WHERE dedupGroupKey = :groupKey AND dedupGroupKey != ''")
    suspend fun markReadByGroup(groupKey: String)

    @Query("UPDATE job_listings SET isRead = 1 WHERE matchesFilters = 1 AND isHidden = 0")
    suspend fun markAllMatchingRead()

    @Query("UPDATE job_listings SET fullDescription = :fullDescription, fullDescriptionFetchedAt = :fetchedAt, contractType = CASE WHEN :contractType != '' THEN :contractType ELSE contractType END WHERE id = :id")
    suspend fun updateFullDescription(id: String, fullDescription: String, fetchedAt: Long, contractType: String)

    @Query("UPDATE job_listings SET applicationStatus = :status WHERE id = :id")
    suspend fun updateApplicationStatus(id: String, status: String)

    @Query("UPDATE job_listings SET applicationStatus = :status WHERE dedupGroupKey = :groupKey AND dedupGroupKey != ''")
    suspend fun updateApplicationStatusByGroup(groupKey: String, status: String)
}

@Dao
interface PortalStateDao {
    @Query("SELECT * FROM portal_states")
    fun observeAll(): Flow<List<PortalStateEntity>>

    @Query("SELECT * FROM portal_states")
    suspend fun getAllSync(): List<PortalStateEntity>

    @Query("SELECT * FROM portal_states WHERE portalId = :portalId LIMIT 1")
    suspend fun getById(portalId: String): PortalStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: PortalStateEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(states: List<PortalStateEntity>)

    @Query("UPDATE portal_states SET enabled = :enabled WHERE portalId = :portalId")
    suspend fun setEnabled(portalId: String, enabled: Boolean)

    @Query("UPDATE portal_states SET pausedUntilMs = 0, consecutiveBlocks = 0, lastStatusMessage = 'Pozastavení zrušeno' WHERE portalId = :portalId")
    suspend fun clearPause(portalId: String)

    @Query("UPDATE portal_states SET loggedInHint = :loggedIn WHERE portalId = :portalId")
    suspend fun setLoggedInHint(portalId: String, loggedIn: Boolean)
}

@Dao
interface SourceHealthDao {
    @Query("SELECT * FROM source_health ORDER BY sourceName ASC")
    fun observeAll(): Flow<List<SourceHealthEntity>>

    @Query("SELECT * FROM source_health WHERE state IN ('PAUSED_COOLDOWN', 'DEGRADED') ORDER BY lastFailureAt DESC")
    fun observeProblematic(): Flow<List<SourceHealthEntity>>

    @Query("SELECT * FROM source_health")
    suspend fun getAllSync(): List<SourceHealthEntity>

    @Query("SELECT * FROM source_health WHERE sourceId = :sourceId LIMIT 1")
    suspend fun getById(sourceId: String): SourceHealthEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SourceHealthEntity)

    @Query("UPDATE source_health SET state = :state WHERE sourceId = :sourceId")
    suspend fun setState(sourceId: String, state: String)

    @Query("UPDATE source_health SET state = 'HEALTHY', consecutiveFailures = 0, cooldownUntilAt = 0, lastFailureReason = 'NONE', lastErrorMessage = '' WHERE sourceId = :sourceId")
    suspend fun clearCooldown(sourceId: String)
}

@Dao
interface DataUsageDao {
    @Query("SELECT * FROM data_usage ORDER BY dayEpoch DESC")
    fun observeAll(): Flow<List<DataUsageEntity>>

    @Query("SELECT * FROM data_usage WHERE dayEpoch >= :sinceDayEpoch")
    suspend fun getSinceSync(sinceDayEpoch: Long): List<DataUsageEntity>

    @Query("SELECT * FROM data_usage WHERE sourceId = :sourceId AND networkType = :networkType AND dayEpoch = :dayEpoch LIMIT 1")
    suspend fun getEntry(sourceId: String, networkType: String, dayEpoch: Long): DataUsageEntity?

    @Query("SELECT COALESCE(SUM(bytesReceived + bytesSent), 0) FROM data_usage WHERE networkType = 'MOBILE' AND dayEpoch >= :sinceDayEpoch")
    suspend fun getMobileBytesSince(sinceDayEpoch: Long): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DataUsageEntity)

    @Query("DELETE FROM data_usage")
    suspend fun clearAll()
}

@Dao
interface PendingParserFixDao {
    @Query("SELECT * FROM pending_parser_fixes WHERE status = 'PENDING' ORDER BY createdAt DESC")
    fun observePending(): Flow<List<PendingParserFixEntity>>

    @Query("SELECT * FROM pending_parser_fixes ORDER BY createdAt DESC")
    suspend fun getAllSync(): List<PendingParserFixEntity>

    @Query("SELECT * FROM pending_parser_fixes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PendingParserFixEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingParserFixEntity)

    @Query("UPDATE pending_parser_fixes SET status = :status WHERE id = :id")
    suspend fun setStatus(id: String, status: String)
}

@Dao
interface SettingsDao {
    @Query("SELECT value FROM app_kv WHERE key = :key LIMIT 1")
    fun observeValue(key: String): Flow<String?>

    @Query("SELECT value FROM app_kv WHERE key = :key LIMIT 1")
    suspend fun getValue(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: SettingsEntity)
}

@Dao
interface JobApplicationDao {
    @Query("SELECT * FROM job_applications ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<JobApplicationEntity>>

    @Query("SELECT * FROM job_applications ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllSync(): List<JobApplicationEntity>

    @Query("SELECT * FROM job_applications WHERE jobId = :jobId LIMIT 1")
    suspend fun getByJobId(jobId: String): JobApplicationEntity?

    @Query("SELECT * FROM job_applications WHERE jobId IN (:jobIds)")
    suspend fun getByJobIds(jobIds: List<String>): List<JobApplicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: JobApplicationEntity)

    @Query("DELETE FROM job_applications WHERE jobId = :jobId")
    suspend fun deleteByJobId(jobId: String)

    @Query("DELETE FROM job_applications WHERE jobId IN (:jobIds)")
    suspend fun deleteByJobIds(jobIds: List<String>)
}

@Dao
interface InterviewRoundDao {
    @Query("SELECT * FROM interview_rounds ORDER BY roundNumber ASC, id ASC")
    fun observeAll(): Flow<List<InterviewRoundEntity>>

    @Query("SELECT * FROM interview_rounds WHERE jobId = :jobId ORDER BY roundNumber ASC, id ASC")
    fun observeForJob(jobId: String): Flow<List<InterviewRoundEntity>>

    @Query("SELECT * FROM interview_rounds WHERE jobId = :jobId ORDER BY roundNumber ASC, id ASC")
    suspend fun getForJobSync(jobId: String): List<InterviewRoundEntity>

    @Query("SELECT * FROM interview_rounds WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): InterviewRoundEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: InterviewRoundEntity): Long

    @Update
    suspend fun update(entity: InterviewRoundEntity)

    @Query("UPDATE interview_rounds SET jobId = :newJobId WHERE jobId IN (:oldJobIds)")
    suspend fun reassignJobIds(oldJobIds: List<String>, newJobId: String)

    @Query("DELETE FROM interview_rounds WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM interview_rounds WHERE jobId = :jobId")
    suspend fun deleteForJob(jobId: String)

    @Query("DELETE FROM interview_rounds WHERE jobId IN (:jobIds)")
    suspend fun deleteForJobs(jobIds: List<String>)
}

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    fun observeProfile(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    suspend fun getProfileSync(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserProfileEntity)

    @Query("DELETE FROM user_profile")
    suspend fun deleteAll()
}

@Dao
interface LearnedPreferenceDao {
    @Query("SELECT * FROM learned_preference_profile WHERE id = 1 LIMIT 1")
    fun observeLearned(): Flow<LearnedPreferenceEntity?>

    @Query("SELECT * FROM learned_preference_profile WHERE id = 1 LIMIT 1")
    suspend fun getLearnedSync(): LearnedPreferenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LearnedPreferenceEntity)

    @Query("DELETE FROM learned_preference_profile")
    suspend fun deleteAll()
}

@Dao
interface JobFeedbackDao {
    @Query("SELECT * FROM job_feedback_signals ORDER BY createdAtEpochMs DESC")
    fun observeAll(): Flow<List<JobFeedbackEntity>>

    @Query("SELECT * FROM job_feedback_signals ORDER BY createdAtEpochMs DESC")
    suspend fun getAllSync(): List<JobFeedbackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: JobFeedbackEntity)

    @Query("DELETE FROM job_feedback_signals WHERE canonicalKey = :canonicalKey")
    suspend fun deleteByCanonicalKey(canonicalKey: String)

    @Query("DELETE FROM job_feedback_signals WHERE jobId = :jobId")
    suspend fun deleteByJobId(jobId: String)

    @Query("DELETE FROM job_feedback_signals")
    suspend fun deleteAll()
}
