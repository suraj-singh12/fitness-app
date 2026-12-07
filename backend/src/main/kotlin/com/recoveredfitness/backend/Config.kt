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
    val maxDocumentsPerKind: Int = 1000
) {
    init {
        require(bcryptCost in 4..16) { "BCRYPT_COST must be between 4 and 16" }
        require(port in 0..65535) { "PORT out of range" }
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
                maxDocumentsPerKind = int("MAX_DOCUMENTS_PER_KIND", d.maxDocumentsPerKind)
            )
        }
    }
}
