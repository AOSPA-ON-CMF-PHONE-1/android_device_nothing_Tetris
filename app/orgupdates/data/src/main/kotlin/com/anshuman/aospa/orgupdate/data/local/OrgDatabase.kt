/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface OrganizationDao {
    @Query("SELECT * FROM organization_profile WHERE login = :login LIMIT 1")
    fun observe(login: String): Flow<OrganizationEntity?>

    @Query("SELECT * FROM organization_profile WHERE login = :login LIMIT 1")
    fun get(login: String): OrganizationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(entity: OrganizationEntity)
}

@Dao
interface RepoDao {
    @Query("SELECT * FROM repositories ORDER BY pushed_at_millis DESC, name ASC")
    fun observeAll(): Flow<List<RepoEntity>>

    @Query("SELECT * FROM repositories WHERE name = :repoName LIMIT 1")
    fun observeByName(repoName: String): Flow<RepoEntity?>

    @Query("SELECT * FROM repositories ORDER BY pushed_at_millis DESC, name ASC")
    fun getAll(): List<RepoEntity>

    @Query("SELECT * FROM repositories WHERE name = :repoName LIMIT 1")
    fun getByName(repoName: String): RepoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(repos: List<RepoEntity>)

    @Query("DELETE FROM repositories WHERE org_login = :orgLogin AND name NOT IN (:activeNames)")
    fun deleteRemovedRepos(orgLogin: String, activeNames: List<String>)
}

@Dao
interface CommitDao {
    @Query("SELECT * FROM commits ORDER BY timestamp_millis DESC, repo_name ASC, sha ASC")
    fun observeAll(): Flow<List<CommitEntity>>

    @Query(
        "SELECT * FROM commits WHERE repo_name = :repoName " +
            "ORDER BY timestamp_millis DESC, sha ASC",
    )
    fun observeByRepo(repoName: String): Flow<List<CommitEntity>>

    @Query("SELECT * FROM commits ORDER BY timestamp_millis DESC, repo_name ASC, sha ASC")
    fun getAll(): List<CommitEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(commits: List<CommitEntity>)
}

@Dao
interface CommitDetailDao {
    @Query("SELECT * FROM commit_details_cache WHERE repo_name = :repoName AND sha = :sha LIMIT 1")
    fun get(repoName: String, sha: String): CommitDetailCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(entity: CommitDetailCacheEntity)

    @Query("DELETE FROM commit_details_cache WHERE fetched_at_millis < :olderThanMillis")
    fun pruneOlderThan(olderThanMillis: Long)
}

@Dao
interface EtagDao {
    @Query("SELECT etag FROM etag_cache WHERE cache_key = :key LIMIT 1")
    fun getEtag(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putEtag(entity: EtagCacheEntity)

    @Query("DELETE FROM etag_cache")
    fun clearAll()
}

@Database(
    entities = [
        OrganizationEntity::class,
        RepoEntity::class,
        CommitEntity::class,
        CommitDetailCacheEntity::class,
        EtagCacheEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class OrgDatabase : RoomDatabase() {
    abstract fun organizationDao(): OrganizationDao
    abstract fun repoDao(): RepoDao
    abstract fun commitDao(): CommitDao
    abstract fun commitDetailDao(): CommitDetailDao
    abstract fun etagDao(): EtagDao

    companion object {
        @Volatile
        private var instance: OrgDatabase? = null

        fun getInstance(context: Context): OrgDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    OrgDatabase::class.java,
                    "aospa_org_updates.db",
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
