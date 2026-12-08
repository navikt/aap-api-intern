package no.nav.aap.api.kelvin

import no.nav.aap.api.intern.SakStatusMeldekortbackend
import no.nav.aap.api.intern.behandlingsflyt.SakstatusFraKelvin
import no.nav.aap.api.postgres.BehandlingsRepository
import no.nav.aap.api.postgres.SakStatusRepository
import no.nav.aap.api.sak.KelvinStatus
import no.nav.aap.api.sak.NåværendeEnhet
import no.nav.aap.api.sak.Periode
import no.nav.aap.api.sak.SakStatus
import no.nav.aap.api.sak.YtelseStatus
import no.nav.aap.komponenter.tidslinje.orEmpty
import no.nav.aap.komponenter.verdityper.Tid
import java.time.LocalDate
import no.nav.aap.api.intern.Kilde as KontraktKilde
import no.nav.aap.api.intern.Periode as KontraktPeriode
import no.nav.aap.komponenter.type.Periode as KomponenterPeriode

class KelvinSakService(
    private val sakStatusRepository: SakStatusRepository,
    private val behandlingsRepository: BehandlingsRepository
) {
    fun hentSakStatus(identer: List<String>): List<SakStatus.Kelvin> =
        identer.flatMap { hentSakStatusForIdent(it, OppgaveGateway.hentEnhetForPerson(it)) }

    fun hentSakStatusUtenOppgaveoppslag(identer: List<String>): List<SakStatus.Kelvin> =
        identer.flatMap { hentSakStatusForIdent(it, null to null) }

    /**
     * TODO: lag person-tabell, slik at vi slipper å spørre på hver ident
     */
    private fun hentSakStatusForIdent(ident: String, enhetForPerson: Pair<NåværendeEnhet?, String?>): List<SakStatus.Kelvin> {
        val (enhetinfo, saksnummer) = enhetForPerson

        val behandlingerPerSak = behandlingsRepository.hentVedtaksData(
            ident,
            KomponenterPeriode(Tid.MIN, Tid.MAKS),
        ).groupBy { it.sak.saksnummer }

        return sakStatusRepository.hentSakStatus(ident)
            .map { kelvinSakStatus ->
                val nyesteBehandling = behandlingerPerSak[kelvinSakStatus.sakId]
                    .orEmpty()
                    .maxByOrNull { it.vedtaksDato }
                val periode = nyesteBehandling?.rettighetsTypeTidslinje.orEmpty().let {
                    if (it.isEmpty()) null else it.helePerioden()
                }

                SakStatus.Kelvin(
                    sakId = kelvinSakStatus.sakId,
                    statusKode = when (kelvinSakStatus.statusKode) {
                        SakstatusFraKelvin.SOKNAD_UNDER_BEHANDLING -> KelvinStatus.SOKNAD_UNDER_BEHANDLING
                        SakstatusFraKelvin.REVURDERING_UNDER_BEHANDLING -> KelvinStatus.REVURDERING_UNDER_BEHANDLING
                        SakstatusFraKelvin.FERDIGBEHANDLET -> KelvinStatus.FERDIGBEHANDLET
                    },
                    ytelsestatus = when {
                        kelvinSakStatus.statusKode == SakstatusFraKelvin.SOKNAD_UNDER_BEHANDLING -> YtelseStatus.FOR_VEDTAK
                        // Behandling er kun null før vedtaket er fattet
                        nyesteBehandling == null -> YtelseStatus.FOR_VEDTAK
                        erAvsluttetNå(
                            nyesteBehandling,
                            LocalDate.now()
                        ) -> YtelseStatus.AVSLUTTET

                        else -> YtelseStatus.LOPENDE
                    },
                    periode = periode?.let { Periode(it.fom, it.tom) }
                        ?: kelvinSakStatus.periode.let { Periode(it.fom, it.tom) },
                    enhet = if (enhetinfo != null && kelvinSakStatus.sakId == saksnummer) NåværendeEnhet(
                        oversendtDato = enhetinfo.oversendtDato,
                        oppgaveKategori = enhetinfo.oppgaveKategori,
                        enhet = enhetinfo.enhet,
                        venteAarsak = enhetinfo.venteAarsak,
                        erHasteSak = enhetinfo.erHasteSak
                    ) else null,
                    perioder = nyesteBehandling?.rettighetsTypeTidslinje.orEmpty().segmenter()
                        .map { it.periode }.map { Periode(it.fom, it.tom) },
                    forelopigMaksdato = nyesteBehandling?.foreløpigMaksdato,
                    soknadsdatoer = kelvinSakStatus.søknadsdatoer.orEmpty().sorted(),
                    vedtaksdato = nyesteBehandling?.vedtaksDato,
                )
            }
    }

    fun erAvsluttetNå(behandling: Behandling, nå: LocalDate): Boolean {
        val perioderMedRett = behandling.rettighetsTypeTidslinje.segmenter().map { it.periode }

        val sisteStans = behandling.stansOpphørVurdering.orEmpty().filter { stansEllerOpphør ->
            perioderMedRett.all { periode ->
                periode.tom.isBefore(stansEllerOpphør.fom)
            }
        }.maxByOrNull { it.fom }

        return perioderMedRett.isEmpty() || (sisteStans != null && sisteStans.fom.plusDays(1).isBefore(nå))
    }

    fun hentSakStatusUtenEnhet(identer: List<String>): List<SakStatusMeldekortbackend> {
        return identer.flatMap { ident ->
            sakStatusRepository.hentSakStatus(ident)
                .map {
                    SakStatusMeldekortbackend(
                        KontraktKilde.KELVIN,
                        it.periode.let { KontraktPeriode(it.fom, it.tom) },
                        it.sakId
                    )
                }
        }
    }
}