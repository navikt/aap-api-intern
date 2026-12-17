package no.nav.aap.api

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import no.nav.aap.api.arena.ArenaService
import no.nav.aap.api.kafka.KafkaConfig
import no.nav.aap.api.postgres.initDatasource
import no.nav.aap.api.util.FakeArenaGateway
import no.nav.aap.api.util.Fakes
import no.nav.aap.api.util.PdlGatewayEmpty
import org.testcontainers.containers.wait.strategy.HostPortWaitStrategy
import java.time.Duration
import java.time.temporal.ChronoUnit

fun main() {
    Fakes.start()

    val dbConfig = initDbConfig()
    val dataSource = initDatasource(dbConfig, Metrics.prometheus)

    println("===========================================")
    println("  TestApp kjører på http://localhost:8084")
    println("  Fake Texas kjører på http://localhost:${Fakes.getTexasPort()}")
    println("  Hent token: POST http://localhost:${Fakes.getTexasPort()}/token")
    println("===========================================")

    embeddedServer(Netty, port = 8084) {
        api(
            prometheus = PrometheusMeterRegistry(PrometheusConfig.DEFAULT),
            config = byggAppConfig(dbConfig),
            datasourceFactory = { dataSource },
            arenaService = ArenaService(FakeArenaGateway(), FakeArenaGateway()),
            pdlGateway = PdlGatewayEmpty(),
            modiaProducer = Fakes.getKafka(),
            aapHendelseProducer = Fakes.getAapHendelse(),
            arbeidsoppfølgingProducer = Fakes.getArbeidsoppfølgingHendelse()
        )
        loggStoppOgRyddOpp()
    }.start(wait = true)
}

private fun byggAppConfig(dbConfig: DbConfig): AppConfig {
    return AppConfig(
        arenaoppslag = ArenaoppslagConfig(
            proxyBaseUrl = "http://localhost:${Fakes.getArenaPort()}",
            scope = "test"
        ),
        dbConfig = dbConfig,
        kafka = KafkaConfig(
            brokers = "localhost:9092",
            truststorePath = "",
            keystorePath = "",
            credstorePsw = ""
        ),
        modia = ModiaConfig(topic = "test-modia-topic"),
        aapHendelse = AapHendelseConfig(topic = "test-aap-hendelse-topic")
    )
}

private fun Application.loggStoppOgRyddOpp() {
    // Setter opp virtuell sandkasse lokalt
    monitor.subscribe(ApplicationStopped) { application ->
        application.environment.log.info("TestApp har stoppet")
        Fakes.close()
        // Release resources and unsubscribe from events
        application.monitor.unsubscribe(ApplicationStopped) {}
    }
}

private fun initDbConfig(): DbConfig {
    return if (System.getenv("NAIS_DATABASE_API_INTERN_API_JDBC_URL").isNullOrBlank()) {
        val postgres = postgreSQLContainer()

        DbConfig(
            url = postgres.jdbcUrl,
            username = postgres.username,
            password = postgres.password
        )
    } else {
        DbConfig()
    }.also {
        println("----\nDATABASE URL: \n${it.url}?user=${it.username}&password=${it.password}\n----")
    }
}

fun postgreSQLContainer(): org.testcontainers.postgresql.PostgreSQLContainer {
    val postgres = org.testcontainers.postgresql.PostgreSQLContainer("postgres:18")
    postgres.waitingFor(HostPortWaitStrategy().withStartupTimeout(Duration.of(60L, ChronoUnit.SECONDS)))
    postgres.start()
    return postgres
}