package com.recoveredfitness.backend

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection
import org.flywaydb.core.Flyway

class Db(config: AppConfig) : AutoCloseable {
    val dataSource = HikariDataSource(HikariConfig().apply {
        jdbcUrl = config.jdbcUrl
        username = config.dbUser
        password = config.dbPassword
        maximumPoolSize = config.dbPoolSize
        poolName = "backend"
        connectionTimeout = 5000
    })

    /** Applies pending Flyway migrations (src/main/resources/db/migration). Safe to run on every start. */
    fun migrate(): Int = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate().migrationsExecuted

    fun <T> tx(block: (Connection) -> T): T = dataSource.connection.use { c ->
        c.autoCommit = false
        try {
            block(c).also { c.commit() }
        } catch (e: Throwable) {
            c.rollback()
            throw e
        }
    }

    fun ping(): Boolean = try {
        dataSource.connection.use { c -> c.createStatement().use { it.executeQuery("SELECT 1").use { rs -> rs.next() } } }
    } catch (e: Exception) { false }

    override fun close() = dataSource.close()
}
