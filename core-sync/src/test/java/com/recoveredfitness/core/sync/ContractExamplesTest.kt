package com.recoveredfitness.core.sync

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The JSON files in docs/api/examples are produced here from DTOs (run with UPDATE_EXAMPLES=true to rewrite them),
 * parsed back with the codec, and validated against docs/api/openapi.yaml by tools/validate_openapi.py.
 */
class ContractExamplesTest {
    private val dir = File("../docs/api/examples")

    private val activity = run {
        val streams = listOf(
            StreamDto(StreamKind.LATITUDE, listOf(1_700_000_000_000, 1_700_000_001_000, 1_700_000_002_000), listOf(47.0, 47.00003, 47.00006), "gps:fused"),
            StreamDto(StreamKind.LONGITUDE, listOf(1_700_000_000_000, 1_700_000_001_000, 1_700_000_002_000), listOf(8.0, 8.0, 8.0), "gps:fused"),
            StreamDto(StreamKind.HEART_RATE, listOf(1_700_000_000_000, 1_700_000_001_000, 1_700_000_002_000), listOf(121.0, null, 124.0), "ble:chest-strap")
        )
        val a = ActivityDto("3f2b7c1e-5d4a-4b8e-9c10-0a1b2c3d4e5f", "pixel-7-a1b2", "RUN", 1_700_000_000_000, 1_700_000_002_000, 3600, "Morning run", null, 1_700_000_100_000, "",
            SummaryDto(2000, 2000, 2000, 6.7, 0.0, 0.0), TimingDto(listOf(SegmentDto(0, 1_700_000_000_000, 1_700_000_002_000, 2000))),
            ProvenanceDto("activity-calc/2", mapOf("activityType" to "RUN"), "example-input-hash"), streams)
        a.copy(contentHash = SyncContractJson.contentHash(a))
    }

    private val files: Map<String, JSONObject> = mapOf(
        "push-request-create.json" to SyncContractJson.toJson(PushRequest(deviceId = activity.deviceId, changes = listOf(ChangeDto(activity.id, activity.deviceId, 0, 1, activity = activity)))),
        "push-request-edit-and-delete.json" to SyncContractJson.toJson(PushRequest(deviceId = "tablet-9f", changes = listOf(
            ChangeDto(activity.id, "tablet-9f", 1, 2, activity = activity.copy(streams = null, deviceId = "tablet-9f", name = "Easy run", editedAtMillis = 1_700_000_200_000)),
            ChangeDto("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", "tablet-9f", 2, 3, deleted = true, deletedAtMillis = 1_700_000_300_000)))),
        "push-response.json" to SyncContractJson.toJson(PushResponse(results = listOf(
            ChangeResult(activity.id, ChangeStatus.CONFLICT_RESOLVED, 3, 12, null, ConflictDto(ConflictWinner.CLIENT,
                MetadataDto("Morning run", null, 1_700_000_100_000, "pixel-7-a1b2"), MetadataDto("Easy run", null, 1_700_000_200_000, "tablet-9f"))),
            ChangeResult("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", ChangeStatus.ACCEPTED, 4, 13),
            ChangeResult("bbbbbbbb-bbbb-4ccc-8ddd-eeeeeeeeeeee", ChangeStatus.REJECTED, null, null, "immutable content differs from stored activity")))),
        "changes-response.json" to SyncContractJson.toJson(ChangesResponse(changes = listOf(
            FeedEntry(11, activity.id, 1, false, null, activity), FeedEntry(13, "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", 4, true, 1_700_000_300_000, null)), nextRevision = 13, hasMore = false))
    )

    @Test fun examplesMatchCodecOutputAndParseBack() {
        val update = System.getenv("UPDATE_EXAMPLES") == "true"
        for ((name, json) in files) {
            val file = File(dir, name)
            if (update) { dir.mkdirs(); file.writeText(json.toString(2) + "\n") }
            val onDisk = JSONObject(file.readText())
            assertTrue("$name is stale, rerun with UPDATE_EXAMPLES=true", json.similar(onDisk))
            when {
                name.startsWith("push-request") -> SyncContractJson.pushRequest(onDisk)
                name == "push-response.json" -> SyncContractJson.pushResponse(onDisk)
                else -> SyncContractJson.changesResponse(onDisk)
            }
        }
    }
}
