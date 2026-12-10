package com.recoveredfitness.backend

/** All configuration comes from environment variables. There are no defaults for secrets. */
data class AppConfig(
    val host: String = "0.0.0.0",
    val port: Int = 8080,
    val jdbcUrl: String,
    val dbUser: String,
    val dbPassword: String,
    val dbPoolSize: Int = 10,
    val maxBodyBytes: Long = 64 * 1024,
    val maxSyncBodyBytes: Long = 20L * 1024 * 1024,
    val accessTtlSeconds: Long = 900,
    val refreshTtlSeconds: Long = 30L * 24 * 3600,
    val bcryptCost: Int = 12,
    val authRateLimitPerMinute: Int = 10,
    val apiRateLimitPerMinute: Int = 600,
    val trustProxyHeader: Boolean = false,
    val maxDocumentsPerKind: Int = 1000,
    /** Live activities one account may store. Tombstones are not counted (they hold no personal content and are needed for convergence). */
    val maxActivitiesPerUser: Int = 20_000,
    /** Stored stream points (all kinds, all live activities) one account may hold. 20 million points is roughly 320 MB of raw samples. */
    val maxStreamPointsPerUser: Long = 20_000_000,
    /** Stream points one `/sync/changes` page may carry. A page always holds at least one change, so one oversized activity is still delivered. */
    val maxChangesPagePoints: Long = 1_000_000,
    /** Requests with a missing, malformed or unknown bearer token one client address may make per minute before they are refused without a database lookup. */
    val invalidTokenLimitPerMinute: Int = 60,
    /** A just-rotated refresh token is still accepted for this long, once more, so a lost refresh response or two racing clients do not look like theft. 0 disables. */
    val refreshReuseGraceSeconds: Long = 10
) {
    init {
        require(bcryptCost in 4..16) { "BCRYPT_COST must be between 4 and 16" }
        require(port in 0..65535) { "PORT out of range" }
        require(refreshReuseGraceSeconds >= 0) { "REFRESH_REUSE_GRACE_SECONDS must not be negative" }
    }

    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): AppConfig {
            fun required(k: String) = env[k]?.takeIf { it.isNotEmpty() } ?: throw IllegalStateException("Missing required environment variable $k")
            fun int(k: String, d: Int) = env[k]?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: d
            fun long(k: String, d: Long) = env[k]?.takeIf { it.isNotBlank() }?.toLongOrNull() ?: d
            val d = AppConfig(jdbcUrl = "", dbUser = "", dbPassword = "")
            return AppConfig(
                host = env["BIND_HOST"]?.takeIf { it.isNotBlank() } ?: d.host,
                port = int("PORT", d.port),
                jdbcUrl = required("DATABASE_URL"),
                dbUser = required("DATABASE_USER"),
                dbPassword = required("DATABASE_PASSWORD"),
                dbPoolSize = int("DATABASE_POOL_SIZE", d.dbPoolSize),
                maxBodyBytes = long("MAX_BODY_BYTES", d.maxBodyBytes),
                maxSyncBodyBytes = long("MAX_SYNC_BODY_BYTES", d.maxSyncBodyBytes),
                accessTtlSeconds = long("ACCESS_TOKEN_TTL_SECONDS", d.accessTtlSeconds),
                refreshTtlSeconds = long("REFRESH_TOKEN_TTL_SECONDS", d.refreshTtlSeconds),
                bcryptCost = int("BCRYPT_COST", d.bcryptCost),
                authRateLimitPerMinute = int("AUTH_RATE_LIMIT_PER_MINUTE", d.authRateLimitPerMinute),
                apiRateLimitPerMinute = int("API_RATE_LIMIT_PER_MINUTE", d.apiRateLimitPerMinute),
                trustProxyHeader = env["TRUST_PROXY_HEADER"].equals("true", ignoreCase = true),
                maxDocumentsPerKind = int("MAX_DOCUMENTS_PER_KIND", d.maxDocumentsPerKind),
                maxActivitiesPerUser = int("MAX_ACTIVITIES_PER_USER", d.maxActivitiesPerUser),
                maxStreamPointsPerUser = long("MAX_STREAM_POINTS_PER_USER", d.maxStreamPointsPerUser),
                maxChangesPagePoints = long("MAX_CHANGES_PAGE_POINTS", d.maxChangesPagePoints),
                invalidTokenLimitPerMinute = int("INVALID_TOKEN_LIMIT_PER_MINUTE", d.invalidTokenLimitPerMinute),
                refreshReuseGraceSeconds = long("REFRESH_REUSE_GRACE_SECONDS", d.refreshReuseGraceSeconds)
            )
        }
    }
}
