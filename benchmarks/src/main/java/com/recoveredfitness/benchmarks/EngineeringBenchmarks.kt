package com.recoveredfitness.benchmarks

import com.recoveredfitness.core.domain.ActivityMetrics
import com.recoveredfitness.core.domain.ActivitySummary
import com.recoveredfitness.core.domain.ActivityType
import com.recoveredfitness.core.domain.GeoPoint
import com.recoveredfitness.core.domain.RecordedActivity
import com.recoveredfitness.core.export.GpxCodec
import com.recoveredfitness.core.recording.ActivityCalculator
import com.recoveredfitness.core.recording.CalculationPolicy
import kotlin.math.sin
import kotlin.system.measureTimeMillis

private fun syntheticPoints(count: Int): List<GeoPoint> = (0 until count).map { i ->
    GeoPoint(
        timestampMillis = i * 1_000L,
        latitudeDegrees = 51.5 + i * 0.000009 + sin(i / 50.0) * 0.000001,
        longitudeDegrees = i * 0.000004,
        altitudeMeters = 80.0 + sin(i / 100.0) * 5.0,
        horizontalAccuracyMeters = 5f
    )
}

private fun memoryMb(): Double {
    val runtime = Runtime.getRuntime()
    return (runtime.totalMemory() - runtime.freeMemory()) / 1024.0 / 1024.0
}

fun main() {
    val count = 100_000
    val points = syntheticPoints(count)
    System.gc()
    val beforeMemory = memoryMb()
    lateinit var result: com.recoveredfitness.core.recording.ActivityCalculator.Result
    val calculationMs = measureTimeMillis {
        result = ActivityCalculator(CalculationPolicy.forActivity(ActivityType.RUN)).calculate(points)
    }
    val afterMemory = memoryMb()
    val metrics = ActivityMetrics(1, 1, result.metrics.distanceMeters, 0.0, 0.0, 1.0, 1.0, 1.0)
    val activity = RecordedActivity(ActivitySummary("benchmark", ActivityType.RUN, 0, count * 1_000L, metrics, result.splits), points)
    lateinit var gpx: String
    val exportMs = measureTimeMillis { gpx = GpxCodec().export(activity) }
    var importedCount = 0
    val importMs = measureTimeMillis { importedCount = GpxCodec().import(gpx).size }
    println("benchmark=calculation points=$count accepted=${result.acceptedPoints.size} rejected=${result.rejectedPointCount} elapsedMs=$calculationMs memoryDeltaMb=%.2f".format(afterMemory - beforeMemory))
    println("benchmark=gpx-export points=$count bytes=${gpx.length} elapsedMs=$exportMs")
    println("benchmark=gpx-import points=$importedCount elapsedMs=$importMs")
    println("environment=jvm-${System.getProperty("java.version")} host-utc-${java.time.Instant.now()} deterministic-synthetic")
}
