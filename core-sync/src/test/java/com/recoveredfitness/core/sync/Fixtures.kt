package com.recoveredfitness.core.sync

object Fixtures {
    fun dto(id: String, name: String? = "run", start: Long = 1_700_000_000_000): ActivityDto {
        val t = listOf(start, start + 1000, start + 2000)
        val a = ActivityDto(id, "phone-1", "RUN", start, start + 2000, null, name, null, start + 100_000, "", SummaryDto(2000, 2000, 2000, 6.7, 0.0, 0.0), TimingDto(), null,
            listOf(StreamDto(StreamKind.LATITUDE, t, listOf(47.0, 47.00003, 47.00006), "gps")))
        return a.copy(contentHash = SyncContractJson.contentHash(a))
    }
}
