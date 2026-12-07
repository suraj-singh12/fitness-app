package com.recoveredfitness.backend

fun main() {
    val server = BackendServer(AppConfig.fromEnv()).start()
    Runtime.getRuntime().addShutdownHook(Thread { server.close() })
    Thread.currentThread().join()
}
