package com.icesi.smartgrid.nucleo.persistencia;

import com.icesi.smartgrid.nucleo.analitica.CalculadorBalance;
import com.icesi.smartgrid.nucleo.dominio.ClaseRiesgo;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalance;
import com.icesi.smartgrid.nucleo.dominio.ResultadoBalanceCircuito;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.Hallazgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioBalance.TipoHallazgo;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios.Asignacion;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios.IntentoFallido;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioUsuarios.Usuario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoriosUsuariosBalanceTest {

    /** Hash BCrypt de ejemplo (formato valido para el CHECK de usuario.hash_clave). */
    private static final String HASH = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";
    private static final String OTRO_HASH = "$2b$12$abcdefghijklmnopqrstuuJ9Qm8bM6g8yRkq3o8m2Yx1Qy5ZQxW9a";

    private EjecutorSql sql;
    private RepositorioUsuarios usuarios;
    private RepositorioBalance balance;

    @BeforeEach
    void baseConCircuitos() {
        sql = new EjecutorSql(BaseDatosPrueba.nueva());
        usuarios = new RepositorioUsuarios(sql);
        balance = new RepositorioBalance(sql);
        sql.actualizar("INSERT INTO circuito VALUES ('MT-01','Norte','Comuna 2'), ('MT-02','Sur','Comuna 22')");
        sql.actualizar("INSERT INTO transformador VALUES ('T-101','S01','MT-01',3.46,-76.51,'Comuna 2'), "
                + "('T-102','S02','MT-01',3.46,-76.53,'Comuna 2'), ('T-201','S01','MT-02',3.37,-76.53,'Comuna 22')");
    }

    @Nested
    class Usuarios {

        @Test
        void crearYConsultar() {
            long id = usuarios.crear("op1", HASH, "OPERADOR");

            Usuario op1 = usuarios.porNombre("op1").orElseThrow();
            assertEquals(new Usuario(id, "op1", HASH, "OPERADOR", true, 0, null), op1);
            assertTrue(op1.puedeIngresar());
            assertEquals(Optional.of(op1), usuarios.porId(id));
            assertEquals(Optional.empty(), usuarios.porNombre("nadie"));
            assertEquals(List.of("op1"), usuarios.listar().stream().map(Usuario::nombre).toList());
        }

        @Test
        void laBaseRechazaClavesSinHashNombresRepetidosYRolesInexistentes() {
            usuarios.crear("op1", HASH, "OPERADOR");

            assertThrows(ErrorPersistencia.class, () -> usuarios.crear("op2", "clave-en-texto-plano", "OPERADOR"));
            assertThrows(ErrorPersistencia.class, () -> usuarios.crear("op1", HASH, "OPERADOR"));
            assertThrows(ErrorPersistencia.class, () -> usuarios.crear("op3", HASH, "SUPERUSUARIO"));
        }

        @Test
        void actualizarRolActivoYClave() {
            long id = usuarios.crear("ana", HASH, "OPERADOR");

            assertTrue(usuarios.actualizar(id, "ANALISTA", false));
            assertTrue(usuarios.cambiarClave(id, OTRO_HASH));
            assertFalse(usuarios.actualizar(999, "ADMIN", true));

            Usuario ana = usuarios.porId(id).orElseThrow();
            assertEquals(List.of("ANALISTA", false, OTRO_HASH), List.of(ana.rol(), ana.activo(), ana.hashClave()));
            assertFalse(ana.puedeIngresar(), "inactivo");
        }

        @Test
        void alQuintoIntentoFallidoSeBloqueaLaCuenta() {
            long id = usuarios.crear("op1", HASH, "OPERADOR");

            for (int i = 1; i <= 4; i++) {
                assertEquals(Optional.of(new IntentoFallido(i, false)), usuarios.registrarIntentoFallido("op1"));
            }
            assertEquals(Optional.of(new IntentoFallido(5, true)), usuarios.registrarIntentoFallido("op1"));
            assertEquals(Optional.of(new IntentoFallido(5, true)), usuarios.registrarIntentoFallido("op1"),
                    "sigue en 5 (el CHECK de la tabla no permite mas)");
            assertFalse(usuarios.porId(id).orElseThrow().puedeIngresar());
            assertEquals(Optional.empty(), usuarios.registrarIntentoFallido("nadie"));
        }

        @Test
        void unIngresoCorrectoReiniciaElContadorPeroNoDesbloquea() {
            long id = usuarios.crear("op1", HASH, "OPERADOR");
            usuarios.registrarIntentoFallido("op1");
            usuarios.registrarIntentoFallido("op1");

            usuarios.registrarIngresoExitoso(id);
            assertEquals(0, usuarios.porId(id).orElseThrow().intentosFallidos());

            for (int i = 0; i < 5; i++) {
                usuarios.registrarIntentoFallido("op1");
            }
            usuarios.registrarIngresoExitoso(id);
            assertTrue(usuarios.porId(id).orElseThrow().bloqueado(), "solo el ADMIN desbloquea");

            assertTrue(usuarios.desbloquear(id));
            Usuario desbloqueado = usuarios.porId(id).orElseThrow();
            assertEquals(List.of(0, false), List.of(desbloqueado.intentosFallidos(), desbloqueado.bloqueado()));
        }

        @Test
        void permisosEfectivosPorRol() {
            long id = usuarios.crear("op1", HASH, "OPERADOR");
            usuarios.crear("admin", HASH, "ADMIN");

            assertTrue(usuarios.tienePermiso("op1", "ALARMAS_ATENDER"));
            assertFalse(usuarios.tienePermiso("op1", "CARGAS_EJECUTAR"));
            assertTrue(usuarios.tienePermiso("admin", "CARGAS_EJECUTAR"));
            assertFalse(usuarios.tienePermiso("nadie", "ALARMAS_ATENDER"));

            usuarios.actualizar(id, "OPERADOR", false);
            assertFalse(usuarios.tienePermiso("op1", "ALARMAS_ATENDER"), "un usuario inactivo no tiene permisos");
        }

        @Test
        void rolesNuevosSeAdministranSinTocarCodigo() {
            usuarios.crearRol("SUPERVISOR", "Supervisor de turno");
            usuarios.otorgarPermiso("SUPERVISOR", "ALARMAS_CONSULTAR");
            usuarios.otorgarPermiso("SUPERVISOR", "ALARMAS_CONSULTAR");   // idempotente
            usuarios.otorgarPermiso("SUPERVISOR", "ESTADO_RED_CONSULTAR");
            usuarios.quitarPermiso("SUPERVISOR", "ESTADO_RED_CONSULTAR");

            assertEquals(List.of("ADMIN", "ANALISTA", "OPERADOR", "SUPERVISOR"), usuarios.roles());
            assertEquals(Set.of("ALARMAS_CONSULTAR"), usuarios.permisosDeRol("SUPERVISOR"));
            assertEquals(Set.of("ALARMAS_CONSULTAR", "ALARMAS_ATENDER", "ESTADO_RED_CONSULTAR", "ASIGNACION_CONSULTAR"),
                    usuarios.permisosDeRol("OPERADOR"));
            assertThrows(ErrorPersistencia.class, () -> usuarios.otorgarPermiso("SUPERVISOR", "INVENTADO"));
        }

        @Test
        void asignacionDeCircuitosYQuienRecibeCadaAlarma() {
            long op1 = usuarios.crear("op1", HASH, "OPERADOR");
            long op2 = usuarios.crear("op2", HASH, "OPERADOR");
            long op3 = usuarios.crear("op3", HASH, "OPERADOR");
            usuarios.asignarCircuito(op1, "MT-01");
            usuarios.asignarCircuito(op1, "MT-02");
            usuarios.asignarCircuito(op1, "MT-01");       // idempotente
            usuarios.asignarCircuito(op2, "MT-01");
            usuarios.asignarCircuito(op3, "MT-01");
            usuarios.actualizar(op3, "OPERADOR", false);  // inactivo: no se le notifica
            usuarios.quitarCircuito(op1, "MT-02");

            assertEquals(List.of(new Asignacion(op1, "MT-01", "Comuna 2")), usuarios.asignacionesDe(op1));
            assertEquals(List.of("op1", "op2"), usuarios.operadoresDeCircuito("MT-01"));
            assertEquals(List.of(), usuarios.operadoresDeCircuito("MT-02"));
            assertThrows(IllegalArgumentException.class, () -> usuarios.asignarCircuito(op1, "MT-99"));
        }
    }

    @Nested
    class Balance {

        private final CalculadorBalance calculador = new CalculadorBalance();

        private ResultadoBalance resultado(String trafo, int mes, double macro, double medidores) {
            return calculador.balance(trafo, mes, List.of(0.0, macro), List.<java.util.Collection<Double>>of(List.of(0.0, medidores)));
        }

        @Test
        void guardarYConsultarPorClase() {
            balance.guardarTransformadores(List.of(
                    resultado("T-101", 1, 30_582.36, 29_516.12),     // 3,49 % NORMAL
                    resultado("T-102", 1, 1_000.0, 850.0)));         // 15 % ALTO_RIESGO

            assertEquals(2, balance.transformadores(null).size());
            List<ResultadoBalance> riesgo = balance.transformadores(ClaseRiesgo.ALTO_RIESGO);
            assertEquals(List.of("T-102"), riesgo.stream().map(ResultadoBalance::transformerId).toList());
            assertEquals(15.0, riesgo.get(0).perdidaPct(), 1e-9);
            assertEquals(resultado("T-101", 1, 30_582.36, 29_516.12), balance.transformadores(ClaseRiesgo.NORMAL).get(0));
        }

        @Test
        void volverACalcularReemplazaElResultado() {
            balance.guardarTransformadores(List.of(resultado("T-102", 1, 1_000.0, 850.0)));
            balance.guardarTransformadores(List.of(resultado("T-102", 1, 1_000.0, 990.0)));

            List<ResultadoBalance> todos = balance.transformadores(null);
            assertEquals(1, todos.size(), "AC-06-2: monolito y distribuido escriben sobre lo mismo");
            assertEquals(ClaseRiesgo.NORMAL, todos.get(0).clase());
        }

        @Test
        void resultadosPorCircuito() {
            ResultadoBalanceCircuito mt01 = calculador.consolidarCircuito("MT-01", 1, List.of(
                    resultado("T-101", 1, 30_582.36, 29_516.12), resultado("T-102", 1, 1_000.0, 850.0)));

            balance.guardarCircuitos(List.of(mt01));

            assertEquals(List.of(mt01), balance.circuitos());
            assertThrows(ErrorPersistencia.class, () -> balance.guardarCircuitos(List.of(
                    new ResultadoBalanceCircuito("MT-99", 1, 1, 1, 0, 0, ClaseRiesgo.NORMAL))));
        }

        @Test
        void losHallazgosSeReemplazanEnCadaEjecucion() {
            balance.reemplazarHallazgos(List.of(
                    new Hallazgo(TipoHallazgo.TRANSFORMADOR, "T-102", 3, 6, 14.2),
                    new Hallazgo(TipoHallazgo.CIRCUITO, "MT-01", 4, 6, null)));
            balance.reemplazarHallazgos(List.of(new Hallazgo(TipoHallazgo.TRANSFORMADOR, "T-102", 3, 7, 13.0)));

            List<Hallazgo> vigentes = balance.hallazgos();
            assertEquals(List.of(new Hallazgo(TipoHallazgo.TRANSFORMADOR, "T-102", 3, 7, 13.0)), vigentes);
            assertEquals(5, vigentes.get(0).meses());
        }

        @Test
        void unHallazgoInvalidoNoBorraLosAnteriores() {
            balance.reemplazarHallazgos(List.of(new Hallazgo(TipoHallazgo.TRANSFORMADOR, "T-102", 3, 6, 14.2)));

            assertThrows(ErrorPersistencia.class, () -> balance.reemplazarHallazgos(List.of(
                    new Hallazgo(TipoHallazgo.TRANSFORMADOR, "T-101", 3, 4, 11.0))));   // racha de 2 meses (D-13)

            assertEquals(1, balance.hallazgos().size(), "la transaccion se revirtio entera");
        }
    }

    @Test
    void exigenUnEjecutor() {
        assertThrows(IllegalArgumentException.class, () -> new RepositorioUsuarios(null));
        assertThrows(IllegalArgumentException.class, () -> new RepositorioBalance(null));
    }
}
