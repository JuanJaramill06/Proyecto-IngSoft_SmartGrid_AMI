package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.dominio.Alarma;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.EstadoAlarma;
import com.icesi.smartgrid.nucleo.dominio.Evento;
import com.icesi.smartgrid.nucleo.dominio.OrigenEvento;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.Estado;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.EstadoEntidad;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioEstadoRed.TipoEntidad;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoriosEventosAlarmasEstadoTest {

    private static final Instant T0 = Instant.parse("2025-03-15T10:00:00Z");

    private EjecutorSql sql;
    private RepositorioEventos eventos;
    private RepositorioAlarmas alarmas;
    private RepositorioEstadoRed estados;

    /** Topologia minima: MT-01 (T-101, T-102) y MT-02 (T-201). */
    @BeforeEach
    void baseConTopologia() {
        sql = new EjecutorSql(BaseDatosPrueba.nueva());
        eventos = new RepositorioEventos(sql);
        alarmas = new RepositorioAlarmas(sql);
        estados = new RepositorioEstadoRed(sql);
        sql.actualizar("INSERT INTO circuito VALUES ('MT-01','Norte','Comuna 2'), ('MT-02','Sur','Comuna 22')");
        sql.actualizar("INSERT INTO transformador VALUES "
                + "('T-101','S01','MT-01',3.46,-76.51,'Comuna 2'), ('T-102','S02','MT-01',3.46,-76.53,'Comuna 2'), "
                + "('T-201','S01','MT-02',3.37,-76.53,'Comuna 22')");
    }

    private int contar(String tabla) {
        return sql.consultar("SELECT count(*) FROM " + tabla, f -> f.getInt(1)).get(0);
    }

    @Nested
    class Eventos {

        @Test
        void registrarEsIdempotente() {
            Evento tamper = Evento.deTelemetria("SM-0001", "T-101", T0, "TAMPER_ALARM");

            assertTrue(eventos.registrar(tamper));
            assertFalse(eventos.registrar(tamper), "el reintento no duplica");
            assertEquals(1, contar("evento"));
        }

        @Test
        void elMismoEventoDeOtroOrigenSiSeGuarda() {
            eventos.registrar(Evento.deTelemetria("SM-0001", "T-101", T0, "TAMPER_ALARM"));
            eventos.registrar(Evento.deCuadrilla("SM-0001", "T-101", T0, "TAMPER_ALARM", "sello roto"));

            assertEquals(2, contar("evento"));
        }

        @Test
        void noAceptaEventosNormalesNiCodigosFueraDelCatalogo() {
            assertThrows(ErrorPersistencia.class,
                    () -> eventos.registrar(Evento.deTelemetria("SM-0001", "T-101", T0, "NORMAL")));
            assertThrows(ErrorPersistencia.class,
                    () -> eventos.registrar(Evento.deTelemetria("SM-0001", "T-101", T0, "INVENTADO")));
        }

        @Test
        void deTransformadorDevuelveElRangoEnOrdenConSuOrigen() {
            eventos.registrar(Evento.deCuadrilla("SM-0002", "T-101", T0.plusSeconds(60), "LAST_GASP", "fusible"));
            eventos.registrar(Evento.deTelemetria("SM-0001", "T-101", T0, "TAMPER_ALARM"));
            eventos.registrar(Evento.deTelemetria("SM-0003", "T-102", T0, "TAMPER_ALARM"));        // otro trafo
            eventos.registrar(Evento.deTelemetria("SM-0001", "T-101", T0.plusSeconds(3600), "VOLTAGE_SAG")); // fuera

            List<Evento> enRango = eventos.deTransformador("T-101", T0, T0.plusSeconds(3600));

            assertEquals(List.of(
                    Evento.deTelemetria("SM-0001", "T-101", T0, "TAMPER_ALARM"),
                    new Evento("SM-0002", "T-101", T0.plusSeconds(60), "LAST_GASP", OrigenEvento.CUADRILLA, "fusible")),
                    enRango);
        }
    }

    @Nested
    class Alarmas {

        @Test
        void registrarDevuelveIdCircuitoYHoraDeRegistro() {
            AlarmaRegistrada registrada = alarmas.registrar(Alarma.nueva("SM-0001", "T-101", T0, "LAST_GASP"))
                    .orElseThrow();

            assertTrue(registrada.id() > 0);
            assertEquals("MT-01", registrada.circuitoId());
            assertEquals(EstadoAlarma.NUEVA, registrada.alarma().estado());
            assertNotNull(registrada.creadaEn());
            assertNull(registrada.atendidaEn());
        }

        @Test
        void unCriticoReenviadoNoDuplicaLaAlarma() {
            Alarma alarma = Alarma.nueva("SM-0001", "T-101", T0, "LAST_GASP");

            assertTrue(alarmas.registrar(alarma).isPresent());
            assertEquals(Optional.empty(), alarmas.registrar(alarma), "AC-13-6: no se notifica dos veces");
            assertEquals(1, contar("alarma"));
        }

        @Test
        void soloSeRegistranAlarmasNuevas() {
            Alarma atendida = Alarma.nueva("SM-0001", "T-101", T0, "LAST_GASP").atender("op1");

            assertThrows(IllegalArgumentException.class, () -> alarmas.registrar(atendida));
        }

        @Test
        void porEstadoDevuelveLasMasRecientesPrimeroConLimite() {
            long primera = alarmas.registrar(Alarma.nueva("SM-0001", "T-101", T0, "LAST_GASP")).orElseThrow().id();
            long segunda = alarmas.registrar(Alarma.nueva("SM-0002", "T-101", T0, "LAST_GASP")).orElseThrow().id();
            long tercera = alarmas.registrar(Alarma.nueva("SM-0003", "T-201", T0, "TAMPER_ALARM")).orElseThrow().id();
            alarmas.atender(primera, "op1");

            assertEquals(List.of(tercera, segunda),
                    alarmas.porEstado(EstadoAlarma.NUEVA, 10).stream().map(AlarmaRegistrada::id).toList());
            assertEquals(List.of(tercera),
                    alarmas.porEstado(EstadoAlarma.NUEVA, 1).stream().map(AlarmaRegistrada::id).toList());
            assertEquals(List.of(primera),
                    alarmas.porEstado(EstadoAlarma.ATENDIDA, 10).stream().map(AlarmaRegistrada::id).toList());
        }

        @Test
        void porCircuitosSoloDevuelveLasDeLaZonaDelOperador() {
            alarmas.registrar(Alarma.nueva("SM-0001", "T-101", T0, "LAST_GASP"));
            alarmas.registrar(Alarma.nueva("SM-0002", "T-102", T0, "LAST_GASP"));
            alarmas.registrar(Alarma.nueva("SM-0003", "T-201", T0, "LAST_GASP"));

            assertEquals(List.of("T-101", "T-102"), alarmas.porEstadoEnCircuitos(EstadoAlarma.NUEVA, List.of("MT-01"), 10)
                    .stream().map(a -> a.alarma().transformerId()).sorted().toList());
            assertEquals(List.of(), alarmas.porEstadoEnCircuitos(EstadoAlarma.NUEVA, List.of(), 10));
        }

        @Test
        void atenderUnaVezGanaYLaSegundaNo() {
            long id = alarmas.registrar(Alarma.nueva("SM-0001", "T-101", T0, "LAST_GASP")).orElseThrow().id();

            AlarmaRegistrada atendida = alarmas.atender(id, "op1").orElseThrow();

            assertEquals(EstadoAlarma.ATENDIDA, atendida.alarma().estado());
            assertEquals("op1", atendida.alarma().atendidaPor());
            assertNotNull(atendida.atendidaEn());
            assertEquals(Optional.empty(), alarmas.atender(id, "op2"), "ya estaba atendida");
            assertEquals("op1", alarmas.porId(id).orElseThrow().alarma().atendidaPor());
        }

        @Test
        void atenderUnaAlarmaInexistenteOSinUsuario() {
            assertEquals(Optional.empty(), alarmas.atender(999, "op1"));
            assertEquals(Optional.empty(), alarmas.porId(999));
            assertThrows(IllegalArgumentException.class, () -> alarmas.atender(1, " "));
            assertThrows(IllegalArgumentException.class, () -> alarmas.porEstado(EstadoAlarma.NUEVA, 0));
        }
    }

    @Nested
    class EstadoDeLaRed {

        @Test
        void actualizarGuardaYUnEstadoAtrasadoNoPisaAlReciente() {
            assertTrue(estados.actualizar(TipoEntidad.TRANSFORMADOR, "T-101", Estado.CRITICO, T0.plusSeconds(30)));
            assertFalse(estados.actualizar(TipoEntidad.TRANSFORMADOR, "T-101", Estado.NORMAL, T0),
                    "datagrama fuera de orden");
            assertTrue(estados.actualizar(TipoEntidad.TRANSFORMADOR, "T-101", Estado.ALERTA, T0.plusSeconds(30)),
                    "mismo instante: gana el ultimo en llegar");

            assertEquals(List.of(new EstadoEntidad(TipoEntidad.TRANSFORMADOR, "T-101", Estado.ALERTA, T0.plusSeconds(30))),
                    estados.consultar(TipoEntidad.TRANSFORMADOR, List.of("T-101", "T-999")));
        }

        @Test
        void deCircuitosDevuelveElCircuitoYSusTransformadores() {
            estados.actualizar(TipoEntidad.CIRCUITO, "MT-01", Estado.ALERTA, T0);
            estados.actualizar(TipoEntidad.TRANSFORMADOR, "T-101", Estado.CRITICO, T0);
            estados.actualizar(TipoEntidad.TRANSFORMADOR, "T-102", Estado.NORMAL, T0);
            estados.actualizar(TipoEntidad.TRANSFORMADOR, "T-201", Estado.CRITICO, T0);   // otra zona
            estados.actualizar(TipoEntidad.MEDIDOR, "SM-0001", Estado.CRITICO, T0);

            assertEquals(List.of("CIRCUITO MT-01 ALERTA", "TRANSFORMADOR T-101 CRITICO", "TRANSFORMADOR T-102 NORMAL"),
                    estados.deCircuitos(List.of("MT-01")).stream()
                            .map(e -> e.tipo() + " " + e.id() + " " + e.estado()).toList());
            assertEquals(List.of(), estados.deCircuitos(List.of()));
            assertEquals(List.of(), estados.consultar(TipoEntidad.MEDIDOR, List.of()));
        }
    }

    @Nested
    class FlujoSincronoDelMonolito {

        // Se crea en cada prueba: el @BeforeEach de la clase externa corre despues de construir esta.
        private RepositorioLecturas lecturas() {
            return new RepositorioLecturas(sql);
        }

        @Test
        void lecturaEventoEstadoYAlarmaEntranJuntos() {
            Datagrama critico = Datagrama.deContrato("SM-0001", "T-101", T0, 0.0, 0.0, 4411.2, "LAST_GASP");

            Optional<AlarmaRegistrada> alarma = sql.enTransaccion(() -> {
                lecturas().insertar(critico);
                eventos.registrar(Evento.deTelemetria("SM-0001", "T-101", T0, "LAST_GASP"));
                estados.actualizar(TipoEntidad.TRANSFORMADOR, "T-101", Estado.CRITICO, T0);
                return alarmas.registrar(Alarma.nueva("SM-0001", "T-101", T0, "LAST_GASP"));
            });

            assertTrue(alarma.isPresent());
            assertEquals(List.of(1, 1, 1, 1), List.of(contar("lectura"), contar("evento"), contar("estado_red"),
                    contar("alarma")));
        }

        @Test
        void siFallaLaAlarmaNoQuedaNiLaLectura() {
            Datagrama critico = Datagrama.deContrato("SM-0001", "T-101", T0, 0.0, 0.0, 4411.2, "LAST_GASP");

            assertThrows(ErrorPersistencia.class, () -> sql.enTransaccion(() -> {
                lecturas().insertar(critico);
                eventos.registrar(Evento.deTelemetria("SM-0001", "T-101", T0, "LAST_GASP"));
                alarmas.registrar(Alarma.nueva("SM-0001", "T-999", T0, "LAST_GASP")); // transformador inexistente
            }));

            assertEquals(List.of(0, 0, 0), List.of(contar("lectura"), contar("evento"), contar("alarma")));
        }
    }
}
