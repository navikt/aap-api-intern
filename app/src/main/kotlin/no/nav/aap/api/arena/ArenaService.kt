package no.nav.aap.api.arena

import io.micrometer.core.instrument.MeterRegistry
import no.nav.aap.api.Metrics
import no.nav.aap.api.WithMetrics
import no.nav.aap.api.intern.ArenaSakMedVedtakResponse
import no.nav.aap.api.intern.ArenaSakOppsummering
import no.nav.aap.api.intern.ArenaSakPerson
import no.nav.aap.api.intern.ArenaSakerResponse
import no.nav.aap.api.intern.ArenaVedtakDetaljer
import no.nav.aap.api.intern.ArenaVedtakfakta
import no.nav.aap.api.intern.PeriodeInkludert11_17
import no.nav.aap.api.intern.PerioderInkludert11_17Response
import no.nav.aap.api.intern.PersonEksistererIAAPArena
import no.nav.aap.api.maksimum.InternVedtak
import no.nav.aap.api.maksimum.InternVedtakUtenUtbetaling
import no.nav.aap.api.sak.ArenaStatus
import no.nav.aap.api.sak.Periode
import no.nav.aap.api.sak.SakStatus
import no.nav.aap.api.util.fraKontrakt
import no.nav.aap.api.util.fraKontraktUtenUtbetaling
import no.nav.aap.arenaoppslag.kontrakt.apiv1.ArenaVedtak
import no.nav.aap.arenaoppslag.kontrakt.apiv1.HarHistorikkRequest
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SakerResponse
import no.nav.aap.arenaoppslag.kontrakt.intern.InternVedtakRequest
import no.nav.aap.arenaoppslag.kontrakt.intern.ManuellFordelingsgrunnlagResponse
import no.nav.aap.arenaoppslag.kontrakt.intern.SakerRequest
import no.nav.aap.arenaoppslag.kontrakt.intern.Status
import no.nav.aap.arenaoppslag.kontrakt.modeller.Maksimum
import org.slf4j.LoggerFactory
import java.time.LocalDate
import no.nav.aap.arenaoppslag.kontrakt.apiv1.ArenaSakMedVedtakResponse as ArenaSakMedVedtakResponseV1
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SakerRequest as SakerRequestV1
import no.nav.aap.arenaoppslag.kontrakt.intern.SakStatus as ArenaSakStatus

class ArenaService(
    private val arena: IArenaoppslagGateway,
    private val arenaHistorikk: IArenaoppslagGateway,
) : WithMetrics {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun registrerMetrics(registry: MeterRegistry) {
        (arena as? WithMetrics)?.registrerMetrics(registry)
        (arenaHistorikk as? WithMetrics)?.registrerMetrics(registry)
    }

    suspend fun eksistererIAapArena(
        callId: String, personIdenter: List<String>
    ): PersonEksistererIAAPArena {
        val aapHistorikkForPerson = arenaHistorikk.hentPersonHarHistorikkIArena(
            callId, HarHistorikkRequest(personIdenter.first())
        )
        return PersonEksistererIAAPArena(aapHistorikkForPerson.harHistorikk)
    }

    suspend fun aktivitetfase(
        callId: String, vedtakRequest: InternVedtakRequest
    ): PerioderInkludert11_17Response {
        val arenaSvar = arena.hentPerioderInkludert11_17(callId, vedtakRequest)

        return PerioderInkludert11_17Response(
            perioder = arenaSvar.perioder.map { periode ->
                PeriodeInkludert11_17(
                    periode = periode.periode.let {
                        no.nav.aap.api.intern.Periode(
                            it.fraOgMedDato, it.tilOgMedDato
                        )
                    },
                    aktivitetsfaseKode = periode.aktivitetsfaseKode,
                    aktivitetsfaseNavn = periode.aktivitetsfaseNavn,
                )
            })
    }

    suspend fun hentSaker(callId: String, personIdenter: List<String>): List<SakStatus.Arena> {
        val sakerRequest = SakerRequest(personIdenter)
        return arena.hentSakerByFnr(callId, sakerRequest).map {
            arenaSakStatusTilDomene(it)
        }
    }

    private fun arenaSakStatusTilDomene(arenaSakStatus: ArenaSakStatus) =
        SakStatus.Arena(
            sakId = arenaSakStatus.sakId, statusKode = when (arenaSakStatus.statusKode) {
                Status.AVSLU -> ArenaStatus.AVSLU
                Status.FORDE -> ArenaStatus.FORDE
                Status.GODKJ -> ArenaStatus.GODKJ
                Status.INNST -> ArenaStatus.INNST
                Status.IVERK -> ArenaStatus.IVERK
                Status.KONT -> ArenaStatus.KONT
                Status.MOTAT -> ArenaStatus.MOTAT
                Status.OPPRE -> ArenaStatus.OPPRE
                Status.REGIS -> ArenaStatus.REGIS
                Status.UKJENT -> ArenaStatus.UKJENT
            }, periode = Periode(
                arenaSakStatus.periode.fraOgMedDato, arenaSakStatus.periode.tilOgMedDato
            )
        )

    suspend fun hentPerioder(
        callId: String,
        vedtakRequest: InternVedtakRequest,
    ): List<no.nav.aap.api.intern.Periode> {
        return arena.hentPerioder(callId, vedtakRequest).perioder
    }

    suspend fun hentSakerForPerson(
        callId: String, personidentifikator: String
    ): ArenaSakerResponse {
        return arena.hentSakerForPerson(callId, SakerRequestV1(personidentifikator)).toResponse()
    }

    suspend fun hentManuellFordelingsgrunnlag(
        callId: String, personidentifikator: String
    ): ManuellFordelingsgrunnlagResponse? {
        return arena.hentManuellFordelingsgrunnlag(callId, personidentifikator)
    }

    suspend fun hentVedtakUtenUtbetaling(
        callId: String, vedtakRequest: InternVedtakRequest
    ): List<InternVedtakUtenUtbetaling> {
        return maksimum(callId, vedtakRequest).vedtak.map { it.fraKontraktUtenUtbetaling() }
            .sortedWith(compareBy(nullsLast()) {
                it.periode.tilOgMedDato ?: it.periode.fraOgMedDato
            })
    }

    suspend fun hentVedtak(callId: String, vedtakRequest: InternVedtakRequest): List<InternVedtak> {
        return maksimum(callId, vedtakRequest).fraKontrakt().vedtak
            .sortedWith(compareBy(nullsLast()) {
                it.periode.tilOgMedDato ?: it.periode.fraOgMedDato
            })
    }

    suspend fun harAktiveVedtak(callId: String, personidentifikator: String): Boolean {
        return arena.hentVedtak(callId, personidentifikator)
            .filterNot { it.erStans() }
            .any { it.erAktivt() }
    }

    private fun ArenaVedtak.erAktivt(): Boolean {
        val iDag = LocalDate.now()
        val fraOgMed = fraOgMed ?: return false
        val tilDato = tilDato ?: return false
        return iDag in fraOgMed..tilDato
    }

    private suspend fun maksimum(
        callId: String, vedtakRequest: InternVedtakRequest
    ): Maksimum {
        val requestFraOgMed = vedtakRequest.fraOgMedDato
        val requestTilOgMed = vedtakRequest.tilOgMedDato

        val hentMaksimum = arena.hentMaksimum(callId, vedtakRequest).let {
            val utenUgyldigeVedtak = ArenaVedtakFilter.filtrerUgyldigeVedtak(it.vedtak)

            // Midlertidig duplisering av kode for å verifisere filtrering av ugyldige vedtak
            val utenUgyldigeVedtakFiltrert = utenUgyldigeVedtak.filter { vedtak ->
                val utfallkode = vedtak.utfallkode == "JA"

                val fraOgMedDato = vedtak.periode.fraOgMedDato

                // Gjør dato-filter også i kode, i påvente av filteret fjernes fra arenaoppslag
                val tilOgMedDato = vedtak.periode.tilOgMedDato
                val requestDatoFilter =
                    fraOgMedDato != null &&
                            (tilOgMedDato == null || fraOgMedDato <= tilOgMedDato) &&
                            (tilOgMedDato == null || tilOgMedDato >= requestFraOgMed) &&
                            fraOgMedDato <= requestTilOgMed

                if (!requestDatoFilter) {
                    val ugyldig =
                        tilOgMedDato?.let { fraOgMedDato != null && fraOgMedDato > tilOgMedDato }
                    log.info("Vedtak filtrert ut pga requestDatoFil3ter. Noop. Request-datoer: $requestFraOgMed og dato: $requestTilOgMed. Vedtak-fra: $fraOgMedDato og til $tilOgMedDato. Status: ${vedtak.status}. Type: ${vedtak.vedtaksTypeKode}. Ugyldig: $ugyldig.")
                }

                val vedtaktypeBetingelser = vedtak.vedtaksTypeKode in listOf("O", "E", "G", "S")

                val vedtakstatusKode = vedtak.status in listOf("IVERK", "AVSLU")

                vedtaktypeBetingelser and vedtakstatusKode and utfallkode
            }
            // Slutt duplisering av kode

            val resultat = it.copy(vedtak = it.vedtak.filter { vedtak ->
                // Gjenskaper filter i Arenaoppslag for å kunne
                // https://github.com/navikt/aap-arenaoppslag/blob/0506908b60c81103882386a3ed8572bb5e7d17bf/app/src/main/kotlin/no/nav/aap/arenaoppslag/database/MaksimumRepository.kt#L210
                /*
                           AND utfallkode = 'JA'
                           AND vedtaktypekode IN ('O', 'E', 'G', 'S')
                           AND vedtakstatuskode IN ('IVERK', 'AVSLU')
                           AND (fra_dato <= til_dato OR til_dato IS NULL)
                           AND (til_dato >= ? OR til_dato IS NULL)
                           AND fra_dato <= ?
                 */
                val utfallkode = vedtak.utfallkode == "JA"

                val fraOgMedDato = vedtak.periode.fraOgMedDato
                val tilOgMedDato = vedtak.periode.tilOgMedDato
                val datoBetingelser =
                    fraOgMedDato == null || tilOgMedDato == null || fraOgMedDato <= tilOgMedDato

                // Gjør dato-filter også i kode, i påvente av filteret fjernes fra arenaoppslag
                val requestDatoFilter =
                    fraOgMedDato != null &&
                            (tilOgMedDato == null || fraOgMedDato <= tilOgMedDato) &&
                            (tilOgMedDato == null || tilOgMedDato >= requestFraOgMed) &&
                            fraOgMedDato <= requestTilOgMed

                Metrics.requestDatoFilter(requestDatoFilter)

                if (!requestDatoFilter) {
                    val ugyldig =
                        tilOgMedDato?.let { fraOgMedDato != null && fraOgMedDato > tilOgMedDato }
                    log.info("Vedtak filtrert ut pga requestDatoFilter. Request-datoer: $requestFraOgMed og dato: $requestTilOgMed. Vedtak-fra: $fraOgMedDato og til $tilOgMedDato. Status: ${vedtak.status}. Type: ${vedtak.vedtaksTypeKode}. Ugyldig: $ugyldig.")
                }

                val vedtaktypeBetingelser = vedtak.vedtaksTypeKode in listOf("O", "E", "G", "S")

                val vedtakstatusKode = vedtak.status in listOf("IVERK", "AVSLU")

                datoBetingelser and vedtaktypeBetingelser and vedtakstatusKode and utfallkode
            })

            if (utenUgyldigeVedtakFiltrert.map { it.vedtaksId } != resultat.vedtak.map { it.vedtaksId }) {
                val størrelseDiff = utenUgyldigeVedtakFiltrert.size - resultat.vedtak.size
                val bortFiltrerte =
                    resultat.vedtak.filter { it.vedtaksId !in utenUgyldigeVedtakFiltrert.map { v -> v.vedtaksId } }
                        .map {
                            listOf(
                                it.vedtaksId,
                                it.relatertVedtak,
                                it.periode.fraOgMedDato,
                                it.periode.tilOgMedDato,
                                it.status,
                                it.vedtaksTypeKode
                            )
                        }

                log.info("Filtrerte bort ugyldige vedtak. Størrelsediff: $størrelseDiff. Interessante felter $bortFiltrerte")
            }
            resultat
        }

        // Midlertidig logg. Er denne noengang null?
        if (hentMaksimum.vedtak.any { it.utfallkode == null }) {
            log.warn("Maksimum-vedtak med null utfallkode.")
        }

        return hentMaksimum
    }

    suspend fun hentArenaSakMedVedtak(callId: String, sakId: String): ArenaSakMedVedtakResponse? =
        arena.hentArenaSakMedVedtak(callId, sakId)?.toInternResponse()

}


private fun SakerResponse.toResponse() = ArenaSakerResponse(
    saker = saker.map { sak ->
        ArenaSakOppsummering(
            sakId = sak.sakId,
            lopenummer = sak.lopenummer,
            aar = sak.aar,
            antallVedtak = sak.antallVedtak,
            statuskode = sak.statuskode,
            statusnavn = sak.statusnavn,
            sakstype = sak.sakstype,
            regDato = sak.regDato,
            avsluttetDato = sak.avsluttetDato,
        )
    })

private fun ArenaSakMedVedtakResponseV1.toInternResponse() = ArenaSakMedVedtakResponse(
    sakId = sakId,
    opprettetAar = opprettetAar,
    lopenr = lopenr,
    person = ArenaSakPerson(
        personId = person.personId,
        fodselsnummer = person.fodselsnummer,
        fornavn = person.fornavn,
        etternavn = person.etternavn,
    ),
    statuskode = statuskode,
    statusnavn = statusnavn,
    registrertDato = registrertDato,
    avsluttetDato = avsluttetDato,
    vedtak = vedtak.map { v ->
        ArenaVedtakDetaljer(
            vedtakId = v.vedtakId,
            lopenrvedtak = v.lopenrvedtak,
            statusKode = v.statusKode,
            statusNavn = v.statusNavn,
            vedtaktypeKode = v.vedtaktypeKode,
            vedtaktypeNavn = v.vedtaktypeNavn,
            aktivitetsfaseKode = v.aktivitetsfaseKode,
            aktivitetsfaseNavn = v.aktivitetsfaseNavn,
            fraOgMed = v.fraOgMed,
            tilDato = v.tilDato,
            rettighetkode = v.rettighetkode,
            rettighetnavn = v.rettighetnavn,
            utfallkode = v.utfallkode,
            begrunnelse = v.begrunnelse,
            saksbehandler = v.saksbehandler,
            beslutter = v.beslutter,
            relatertVedtak = v.relatertVedtak,
            fakta = v.fakta.map { f ->
                ArenaVedtakfakta(
                    kode = f.kode,
                    navn = f.navn,
                    verdi = f.verdi,
                    registrertDato = f.registrertDato,
                )
            },
        )
    },
)