package no.nav.aap.api.arena

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.jackson.jackson
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import no.nav.aap.api.ArenaoppslagConfig
import no.nav.aap.api.util.TestToken
import no.nav.aap.api.util.AzureTokenGen
import no.nav.aap.api.util.port
import no.nav.aap.arenaoppslag.kontrakt.apiv1.ArenaSakMedVedtakResponse
import no.nav.aap.arenaoppslag.kontrakt.apiv1.ArenaSakPerson
import no.nav.aap.arenaoppslag.kontrakt.apiv1.LopendeVedtakResponse
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SakerResponse
import no.nav.aap.arenaoppslag.kontrakt.apiv1.VedtakForPersonRequest
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import java.time.LocalDateTime
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SakerRequest as SakerRequestV1

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ArenaoppslagGatewayNotFoundTest {

    private var arenaResponse: (suspend (call: io.ktor.server.application.ApplicationCall) -> Unit) = { call ->
        call.respond(SakerResponse(emptyList()))
    }

    private var arenaGetResponse: (suspend (call: io.ktor.server.application.ApplicationCall) -> Unit) = { call ->
        call.respond(
            ArenaSakMedVedtakResponse(
                sakId = "1",
                opprettetAar = 2022,
                lopenr = 1,
                person = ArenaSakPerson(personId = 1, fodselsnummer = "01410028596", fornavn = "Test", etternavn = "Testesen"),
                statuskode = "AKTIV",
                statusnavn = "Aktiv",
                registrertDato = LocalDateTime.of(2022, 1, 1, 0, 0),
                avsluttetDato = null,
                vedtak = emptyList(),
            )
        )
    }

    private val texas = embeddedServer(Netty, port = 0) {
        install(ContentNegotiation) { jackson() }
        routing {
            post("/token") {
                call.respond(TestToken(AzureTokenGen("test", "test").generate(isApp = true)))
            }
        }
    }.start()

    private val arena = embeddedServer(Netty, port = 0) {
        install(ContentNegotiation) {
            jackson {
                registerModule(JavaTimeModule())
                disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            }
        }
        routing {
            post("/api/v1/person/saker") { arenaResponse(call) }
            get("/api/v1/sak/{sakId}") { arenaGetResponse(call) }
            post("/api/v1/person/vedtak/lopende") {
                val request = call.receive<VedtakForPersonRequest>()
                call.respond(LopendeVedtakResponse(request.personidentifikator == "20000000009"))
            }
        }
    }.start()

    @BeforeAll
    fun setup() {
        System.setProperty("nais.token.endpoint", "http://localhost:${texas.port()}/token")
    }

    @AfterAll
    fun tearDown() {
        texas.stop(0L, 0L)
        arena.stop(0L, 0L)
    }

    private fun gateway() = ArenaoppslagGateway(
        arenaoppslagConfig = ArenaoppslagConfig(
            proxyBaseUrl = "http://localhost:${arena.port()}",
            scope = "test",
        ),
    )

    @Test
    fun `hentSakerForPerson returnerer tom liste når Arena svarer 404 Not Found`() = runBlocking {
        arenaResponse = { call ->
            call.respondText(
                text = "\"Fant ikke personen i Arena\"",
                contentType = io.ktor.http.ContentType.Application.Json,
                status = HttpStatusCode.NotFound,
            )
        }

        val response = gateway().hentSakerForPerson(
            callId = "test-call-id",
            req = SakerRequestV1(personidentifikator = "12345678910"),
        )

        assertThat(response).isNotNull
        assertThat(response.saker).isEmpty()
    }

    @Test
    fun `hentSakerForPerson kaster videre når Arena svarer 500`() {
        arenaResponse = { call ->
            call.respondText(
                text = "boom",
                status = HttpStatusCode.InternalServerError,
            )
        }

        assertThrows<Throwable> {
            runBlocking {
                gateway().hentSakerForPerson(
                    callId = "test-call-id",
                    req = SakerRequestV1(personidentifikator = "12345678910"),
                )
            }
        }
    }

    @Test
    fun `hentSakerForPerson returnerer saker når Arena svarer 200`() = runBlocking {
        arenaResponse = { call ->
            call.respond(SakerResponse(emptyList()))
        }

        val response = gateway().hentSakerForPerson(
            callId = "test-call-id",
            req = SakerRequestV1(personidentifikator = "12345678910"),
        )

        assertThat(response.saker).isEmpty()
    }

    @Test
    fun `harLopendeVedtak bruker svaret fra Arena`() = runBlocking<Unit> {
        val gateway = gateway()

        assertThat(gateway.harLopendeVedtak("test-call-id", "20000000009")).isTrue()
        assertThat(gateway.harLopendeVedtak("test-call-id", "20000000010")).isFalse()
    }

    @Test
    fun `hentArenaSakMedVedtak returnerer null når Arena svarer 404`() = runBlocking {
        arenaGetResponse = { call ->
            call.respondText(
                text = "\"Fant ikke saken i Arena\"",
                contentType = io.ktor.http.ContentType.Application.Json,
                status = HttpStatusCode.NotFound,
            )
        }

        val response = gateway().hentArenaSakMedVedtak(callId = "test-call-id", sakId = "1")

        assertThat(response).isNull()
    }

    @Test
    fun `hentArenaSakMedVedtak returnerer sak når Arena svarer 200`() = runBlocking {
        val response = gateway().hentArenaSakMedVedtak(callId = "test-call-id", sakId = "1")

        assertThat(response).isNotNull
        assertThat(response!!.sakId).isEqualTo("1")
        assertThat(response.person.fodselsnummer).isEqualTo("01410028596")
        Unit
    }
}
