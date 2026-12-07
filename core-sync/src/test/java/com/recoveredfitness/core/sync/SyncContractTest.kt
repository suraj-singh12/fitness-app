package com.recoveredfitness.core.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncContractTest {
    private fun activity(name: String? = "Morning run", edited: Long = 100, hr: Double? = 142.0): ActivityDto {
        val streams = listOf(
            StreamDto(StreamKind.HEART_RATE, listOf(0, 1000, 2000), listOf(hr, null, 150.0), "ble:chest"),
            StreamDto(StreamKind.LATITUDE, listOf(0, 1000), listOf(47.0, 47.0001))
        )
        val base = ActivityDto("11111111-1111-4111-8111-111111111111", "dev-a", "RUN", 1_700_000_000_000, 1_700_000_002_000, 3600, name, null, edited, "",
            SummaryDto(2000, 2000, 2000, 11.1, 0.0, 0.0), TimingDto(listOf(SegmentDto(0, 1_700_000_000_000, 1_700_000_002_000, 2000)), emptyList(), emptyList()),
            ProvenanceDto("activity-calc/2", mapOf("activityType" to "RUN"), "abc"), streams)
        return base.copy(contentHash = SyncContractJson.contentHash(base))
    }

    @Test fun pushRequestRoundTripsAndKeepsMissingAsNull() {
        val a = activity()
        val req = PushRequest(deviceId = "dev-a", changes = listOf(ChangeDto(a.id, "dev-a", 0, 1, activity = a)))
        val json = SyncContractJson.toJson(req)
        assertTrue(json.getJSONArray("changes").getJSONObject(0).getJSONObject("activity").getJSONArray("streams").getJSONObject(0).getJSONArray("values").isNull(1))
        assertEquals(req, SyncContractJson.pushRequest(JSONObject(json.toString())))
    }

    @Test fun responsesRoundTrip() {
        val md = MetadataDto("a", null, 5, "dev-a")
        val resp = PushResponse(results = listOf(ChangeResult("x", ChangeStatus.CONFLICT_RESOLVED, 3, 42, null, ConflictDto(ConflictWinner.SERVER, md, md.copy(name = "b"))), ChangeResult("y", ChangeStatus.REJECTED, null, null, "nope")))
        assertEquals(resp, SyncContractJson.pushResponse(JSONObject(SyncContractJson.toJson(resp).toString())))
        val feed = ChangesResponse(changes = listOf(FeedEntry(7, "z", 2, true, 99, null), FeedEntry(8, "w", 1, false, null, activity())), nextRevision = 8, hasMore = false)
        assertEquals(feed, SyncContractJson.changesResponse(JSONObject(SyncContractJson.toJson(feed).toString())))
    }

    @Test fun rejectsUnknownSchemaVersionAndBadStreams() {
        val bad = SyncContractJson.toJson(PushRequest(deviceId = "d", changes = emptyList())).put("schemaVersion", 99)
        assertTrue(runCatching { SyncContractJson.pushRequest(bad) }.isFailure)
        assertTrue(runCatching { StreamDto(StreamKind.HEART_RATE, listOf(1, 1), listOf(1.0, 2.0)) }.isFailure)
        assertTrue(runCatching { StreamDto(StreamKind.HEART_RATE, listOf(1), listOf(1.0), unit = "W") }.isFailure)
    }

    @Test fun contentHashIgnoresMetadataButNotStreams() {
        assertEquals(activity("a").contentHash, activity("b", 999).contentHash)
        assertNotEquals(activity().contentHash, activity(hr = 143.0).contentHash)
    }

    private fun state(a: ActivityDto, version: Int = 1, deleted: Boolean = false) = ServerEntityState(version, deleted, a.contentHash, MetadataDto(a.name, a.notes, a.editedAtMillis, a.deviceId))
    private fun edit(a: ActivityDto, name: String, edited: Long, device: String, base: Int) = ChangeDto(a.id, device, base, base + 1, activity = a.copy(name = name, editedAtMillis = edited, deviceId = device))

    @Test fun createAndIdempotentRetry() {
        val a = activity()
        assertEquals(Resolution.Create, ConflictResolver.resolve(null, ChangeDto(a.id, "dev-a", 0, 1, activity = a)))
        assertEquals(Resolution.Duplicate, ConflictResolver.resolve(state(a), ChangeDto(a.id, "dev-a", 0, 1, activity = a)))
        assertTrue(ConflictResolver.resolve(null, ChangeDto(a.id, "dev-a", 0, 1, activity = a.copy(streams = null))) is Resolution.Reject)
        assertTrue(ConflictResolver.resolve(null, ChangeDto(a.id, "dev-a", 0, 1, activity = a.copy(contentHash = "bad"))) is Resolution.Reject)
    }

    @Test fun immutableContentChangeIsRejected() {
        val a = activity(); val tampered = activity(hr = 99.0)
        assertTrue(ConflictResolver.resolve(state(a), ChangeDto(a.id, "dev-a", 1, 2, activity = tampered)) is Resolution.Reject)
    }

    @Test fun inOrderEditHasNoConflict() {
        val a = activity()
        val r = ConflictResolver.resolve(state(a), edit(a, "Renamed", 200, "dev-a", 1))
        assertEquals(Resolution.ApplyMetadata(2, null), r)
    }

    @Test fun concurrentEditNewerClientWinsAndSurfacesLoser() {
        val a = activity(edited = 100)
        val server = state(a, version = 3).copy(metadata = MetadataDto("Server name", null, 300, "dev-b"))
        val r = ConflictResolver.resolve(server, edit(a, "Client name", 400, "dev-a", 2)) as Resolution.ApplyMetadata
        assertEquals(4, r.newVersion); assertEquals(ConflictWinner.CLIENT, r.conflict!!.winner); assertEquals("Server name", r.conflict!!.server.name)
    }

    @Test fun concurrentEditOlderClientLosesAndTieBreaksOnDevice() {
        val a = activity(edited = 100)
        val server = state(a, version = 3).copy(metadata = MetadataDto("Server name", null, 300, "dev-b"))
        val lost = ConflictResolver.resolve(server, edit(a, "Client name", 200, "dev-a", 2)) as Resolution.KeepServer
        assertEquals(ConflictWinner.SERVER, lost.conflict.winner)
        val tieHigherDevice = ConflictResolver.resolve(server, edit(a, "Client name", 300, "dev-c", 2))
        assertTrue(tieHigherDevice is Resolution.ApplyMetadata)
        val tieLowerDevice = ConflictResolver.resolve(server, edit(a, "Client name", 300, "dev-a", 2))
        assertTrue(tieLowerDevice is Resolution.KeepServer)
    }

    @Test fun futureBaseVersionIsRejected() {
        val a = activity()
        assertTrue(ConflictResolver.resolve(state(a), edit(a, "x", 500, "dev-a", 5)) is Resolution.Reject)
    }

    @Test fun tombstonesAreTerminalAndWinOverEdits() {
        val a = activity()
        val del = ChangeDto(a.id, "dev-a", 1, 2, deleted = true, deletedAtMillis = 10)
        assertEquals(Resolution.ApplyDelete(2, false), ConflictResolver.resolve(state(a), del))
        assertEquals(Resolution.ApplyDelete(4, true), ConflictResolver.resolve(state(a, 3), del))
        assertEquals(Resolution.Duplicate, ConflictResolver.resolve(state(a, 2, deleted = true), del))
        assertEquals(Resolution.Create, ConflictResolver.resolve(null, del))
        assertTrue(ConflictResolver.resolve(state(a, 2, deleted = true), edit(a, "x", 900, "dev-a", 2)) is Resolution.Reject)
        assertFalse(ConflictResolver.resolve(state(a, 2, deleted = true), edit(a, "x", 900, "dev-a", 2)) is Resolution.ApplyMetadata)
    }
}
