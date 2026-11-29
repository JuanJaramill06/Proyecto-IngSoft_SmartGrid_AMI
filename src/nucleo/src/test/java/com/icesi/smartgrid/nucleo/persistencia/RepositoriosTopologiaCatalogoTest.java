package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.dominio.CatalogoEventos;
import com.icesi.smartgrid.nucleo.dominio.Datagrama;
import com.icesi.smartgrid.nucleo.dominio.TopologiaEnMemoria;
import com.icesi.smartgrid.nucleo.dominio.Transformador;
import com.icesi.smartgrid.nucleo.dominio.Validador;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioCatalogo.EntradaCatalogo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoriosTopologiaCatalogoTest {

    private static final Instant AHORA = Instant.parse("2025-03-15T10:00:00Z");

    private EjecutorSql sql;
    private RepositorioTopologia topologia;
    private RepositorioCatalogo catalogo;

    @BeforeEach
    void baseNueva() {
        sql = new EjecutorSql(BaseDatosPrueba.nueva());
        topologia = new RepositorioTopologia(sql);
        catalogo = new RepositorioCatalogo(sql);
    }

    private void cargarListadoPequeno() {
        sql.actualizar("INSERT INTO circuito VALUES ('MT-01','Norte','Comuna 2 (Granada)'), ('MT-02','Sur','Comuna 22')");
        sql.actualizar("INSERT INTO transformador VALUES "
                + "('T-101','Sector-MT-01-S01','MT-01',3.461236,-76.511479,'Comuna 2 (Granada)'), "
                + "('T-201','Sector-MT-02-S01','MT-02',3.37,-76.53,'Comuna 22')");
        sql.actualizar("INSERT INTO medidor VALUES ('MACRO-T-101','T-101',TRUE), ('SM-0001','T-101',FALSE), "
                + "('MACRO-T-201','T-201',TRUE)");
    }

    private Datagrama datagrama(String meterId, String transformerId, String eventCode) {
        return Datagrama.deContrato(meterId, transformerId, AHORA, 120.0, 0.8, 4411.13, eventCode);
    }

    // ------------------------------------------------------------------ topologia

    @Test
    void cargaLaTopologiaComoLaUsaElDominio() {
        cargarListadoPequeno();

        TopologiaEnMemoria red = topologia.cargar();

        assertEquals(List.of(2, 2, 3), List.of(red.totalCircuitos(), red.totalTransformadores(), red.totalMedidores()));
        assertTrue(red.existeTransformador("T-101"));
        assertFalse(red.existeTransformador("T-999"));
        assertEquals(Optional.of("MT-01"), red.circuitoDelTransformador("T-101"));
        assertEquals(Optional.of("Comuna 2 (Granada)"), red.zonaDelTransformador("T-101"));
        assertTrue(red.medidor("MACRO-T-101").orElseThrow().esMacro());
        assertEquals(new Transformador("T-101", "Sector-MT-01-S01", "MT-01", 3.461236, -76.511479, "Comuna 2 (Granada)"),
                red.transformador("T-101").orElseThrow());
    }

    @Test
    void unaBaseSinListadoDaUnaTopologiaVacia() {
        TopologiaEnMemoria red = topologia.cargar();

        assertEquals(0, red.totalTransformadores());
    }

    @Test
    void elValidadorFuncionaConTopologiaYCatalogoLeidosDeLaBase() {
        cargarListadoPequeno();
        Validador validador = new Validador(topologia.cargar(), catalogo.cargar(), () -> AHORA);

        assertEquals(List.of(), validador.validar(datagrama("SM-0001", "T-101", "NORMAL")));
        assertTrue(validador.esCritico(datagrama("SM-0001", "T-101", "LAST_GASP")));
        // RF-01: trafo inexistente, y SM-0001 (real, pero de T-101) tampoco pertenece a T-999.
        assertEquals(2, validador.validar(datagrama("SM-0001", "T-999", "NORMAL")).size());
        assertEquals(1, validador.validar(datagrama("SM-9999", "T-101", "NORMAL")).size(), "RF-01: medidor inexistente");
    }

    // ------------------------------------------------------------------ catalogo

    @Test
    void elCatalogoSembradoEsElPorDefectoDelDominio() {
        CatalogoEventos cargado = catalogo.cargar();

        assertEquals(CatalogoEventos.EVENTOS_POR_DEFECTO, cargado.eventosActivos());
        assertEquals(CatalogoEventos.CRITICOS_POR_DEFECTO, cargado.criticos());
    }

    @Test
    void unCodigoNuevoSeAceptaSinTocarCodigo() {
        // E7 / RF-33: agregar un tipo de evento es configuracion, no un cambio de codigo.
        cargarListadoPequeno();
        catalogo.guardar(new EntradaCatalogo("POWER_RESTORE", "Retorno de energia", false, true));

        Validador validador = new Validador(topologia.cargar(), catalogo.cargar(), () -> AHORA);

        assertEquals(List.of(), validador.validar(datagrama("SM-0001", "T-101", "POWER_RESTORE")));
        assertFalse(validador.esCritico(datagrama("SM-0001", "T-101", "POWER_RESTORE")));
    }

    @Test
    void desactivarOCambiarLaCriticidadSeReflejaAlRecargar() {
        catalogo.guardar(new EntradaCatalogo("VOLTAGE_SAG", "Caida de tension", false, false));
        catalogo.guardar(new EntradaCatalogo("TAMPER_ALARM", "Manipulacion", false, true));

        CatalogoEventos recargado = catalogo.cargar();

        assertFalse(recargado.esValido("VOLTAGE_SAG"), "RF-01c: inactivo = invalido");
        assertTrue(recargado.esValido("TAMPER_ALARM"));
        assertFalse(recargado.esCritico("TAMPER_ALARM"));
        assertEquals(Set.of("LAST_GASP", "OVERLOAD"), recargado.criticos());
        assertEquals(Optional.of(new EntradaCatalogo("VOLTAGE_SAG", "Caida de tension", false, false)),
                catalogo.buscar("VOLTAGE_SAG"));
        assertEquals(5, catalogo.listar().size(), "listar incluye las inactivas");
    }

    @Test
    void laBaseRechazaCambiosQueRompenLasReglasDelCatalogo() {
        assertThrows(ErrorPersistencia.class, () -> catalogo.guardar(
                new EntradaCatalogo("LAST_GASP", "x", true, false)), "un critico no se desactiva");
        assertThrows(ErrorPersistencia.class, () -> catalogo.guardar(
                new EntradaCatalogo("NORMAL", "x", true, true)), "NORMAL nunca es critico");
        assertThrows(ErrorPersistencia.class, () -> catalogo.guardar(
                new EntradaCatalogo("minusculas", "x", false, true)));
        assertEquals(Optional.empty(), catalogo.buscar("minusculas"));
    }

    @Test
    void exigenUnEjecutor() {
        assertThrows(IllegalArgumentException.class, () -> new RepositorioTopologia(null));
        assertThrows(IllegalArgumentException.class, () -> new RepositorioCatalogo(null));
    }
}
