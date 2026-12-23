package com.planner.android.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.planner.android.data.database.AppDatabase
import com.planner.android.data.models.LearningResourceEntity
import com.planner.android.data.models.MutationQueueEntity
import com.planner.android.sync.SupabaseClient
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

data class LearningResourceSaveResult(
    val resource: LearningResourceEntity,
    val created: Boolean
)

class LearningRepository(
    private val database: AppDatabase,
    private val context: Context? = null
) {
    private val learningDao = database.learningDao()
    private val mutationQueueDao = database.mutationQueueDao()

    val allResources: Flow<List<LearningResourceEntity>> = learningDao.getAllResourcesFlow()
    val activeResources: Flow<List<LearningResourceEntity>> = learningDao.getActiveResourcesFlow()

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    private fun toPayloadJson(resource: LearningResourceEntity): String {
        return JSONObject().apply {
            put("id", resource.id)
            put("title", resource.title)
            put("url", resource.url ?: JSONObject.NULL)
            put("provider", resource.provider ?: JSONObject.NULL)
            put("status", resource.status)
            put("progress_percent", resource.progressPercent)
            put("notes", resource.notes ?: JSONObject.NULL)
            put("created_at", resource.createdAt)
            put("updated_at", resource.updatedAt)
            put("deleted_at", resource.deletedAt ?: JSONObject.NULL)
            put("version", resource.version)
        }.toString()
    }

    suspend fun createResource(
        title: String,
        url: String? = null,
        provider: String? = null,
        status: String = "planned"
    ): LearningResourceEntity = createResourceWithResult(
        title = title,
        url = url,
        provider = provider,
        status = status
    ).resource

    suspend fun createResourceWithResult(
        title: String,
        url: String? = null,
        provider: String? = null,
        status: String = "planned"
    ): LearningResourceSaveResult {
        require(title.isNotBlank()) { "Title is required" }
        val normalizedUrl = canonicalUrl(url)

        val result = database.withTransaction {
            if (normalizedUrl != null) {
                learningDao.getActiveResourceByUrl(normalizedUrl)?.let {
                    return@withTransaction LearningResourceSaveResult(it, created = false)
                }
            }

            val now = isoFormat.format(Date())
            val newResource = LearningResourceEntity(
                id = UUID.randomUUID().toString(),
                title = title.trim(),
                url = normalizedUrl,
                provider = provider?.trim(),
                status = status,
                progressPercent = 0,
                createdAt = now,
                updatedAt = now
            )
            learningDao.insertResource(newResource)
            mutationQueueDao.insertMutation(
                MutationQueueEntity(
                    entityType = "learning_resource",
                    entityId = newResource.id,
                    operation = "insert",
                    payloadJson = toPayloadJson(newResource),
                    clientTimestamp = now
                )
            )
            LearningResourceSaveResult(newResource, created = true)
        }

        if (result.created) {
            context?.let { ctx ->
                SupabaseClient.getInstance(ctx).scheduleDebouncedSync()
            }
        }
        return result
    }

    private fun canonicalUrl(url: String?): String? {
        val cleaned = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val withScheme = runCatching {
            if (Uri.parse(cleaned).scheme == null) "https://$cleaned" else cleaned
        }.getOrDefault(cleaned)

        return runCatching {
            val uri = Uri.parse(withScheme)
            val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.")
            if (host.isNullOrBlank()) {
                withScheme
            } else {
                val scheme = uri.scheme ?: "https"
                val port = if (uri.port >= 0) ":${uri.port}" else ""
                val path = uri.encodedPath.orEmpty().trimEnd('/').ifBlank { "/" }
                val query = uri.encodedQuery?.takeIf { it.isNotBlank() }?.let { "?$it" } ?: ""
                "$scheme://$host$port$path$query"
            }
        }.getOrDefault(withScheme)
    }

    suspend fun updateProgress(resourceId: String, progressPercent: Int) {
        val now = isoFormat.format(Date())
        val newStatus = when {
            progressPercent >= 100 -> "completed"
            progressPercent > 0 -> "in_progress"
            else -> "planned"
        }
        learningDao.updateProgress(resourceId, progressPercent, newStatus, now)
        val updated = learningDao.getResourceById(resourceId)

        val payload = if (updated != null) {
            toPayloadJson(updated)
        } else {
            JSONObject().apply {
                put("id", resourceId)
                put("progress_percent", progressPercent)
                put("status", newStatus)
                put("updated_at", now)
            }.toString()
        }

        mutationQueueDao.insertMutation(
            MutationQueueEntity(
                entityType = "learning_resource",
                entityId = resourceId,
                operation = "update",
                payloadJson = payload,
                clientTimestamp = now
            )
        )

        context?.let { ctx ->
            SupabaseClient.getInstance(ctx).scheduleDebouncedSync()
        }
    }

    suspend fun deleteResource(resourceId: String) {
        val now = isoFormat.format(Date())
        val existing = learningDao.getResourceById(resourceId)
        learningDao.softDeleteResource(resourceId, now)

        val payload = if (existing != null) {
            toPayloadJson(existing.copy(deletedAt = now, updatedAt = now))
        } else {
            JSONObject().apply {
                put("id", resourceId)
                put("deleted_at", now)
                put("updated_at", now)
            }.toString()
        }

        mutationQueueDao.insertMutation(
            MutationQueueEntity(
                entityType = "learning_resource",
                entityId = resourceId,
                operation = "delete",
                payloadJson = payload,
                clientTimestamp = now
            )
        )

        context?.let { ctx ->
            SupabaseClient.getInstance(ctx).scheduleDebouncedSync()
        }
    }
}
