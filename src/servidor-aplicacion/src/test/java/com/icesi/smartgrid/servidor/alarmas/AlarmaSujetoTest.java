package com.icesi.smartgrid.servidor.alarmas;

import com.icesi.smartgrid.nucleo.dominio.Alarma;
import com.icesi.smartgrid.nucleo.dominio.EstadoAlarma;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Observer de 13 §2 en el lado distribuido: attach/detach/filtro por zona/lapsed listeners
 * (mismos casos que el {@code AlarmaSujetoTest} del monolito, la logica de notificacion es
 * igual) mas el sondeo propio de D-30 ({@code revisarNuevas}).
 */
class AlarmaSujetoTest {

    private static final class ObservadorDePrueba implements IObs {
        final List<Long> recibidas = new ArrayList<>();
        final Set<String> circuitos;
        boolean conectado = true;

        ObservadorDePrueba(String... circuitos) {
            this.circuitos = Set.of(circuitos);
        }

        @Override
        public boolean update(AvisoAlarma aviso) {
            if (conectado) {
                recibidas.add(aviso.id());
            }
            return conectado;
        }

        @Override
        public boolean interesadoEn(String circuitoId) {
            return circuitos.isEmpty() || circuitos.contains(circuitoId);
        }
    }

    private static AvisoAlarma aviso(long id, String circuito) {
        Instant t = Instant.parse("2025-03-15T10:00:00Z");
        return new AvisoAlarma(id, circuito, "T-101", "SM-0001", "LAST_GASP", t, t);
    }

    private static AlarmaRegistrada registrada(long id, String circuito) {
        Instant t = Instant.parse("2025-03-15T10:00:00Z");
        Alarma alarma = Alarma.nueva("SM-0001", "T-101", t, "LAST_GASP");
        return new AlarmaRegistrada(id, alarma, circuito, t, null);
    }

    @Test
    void cadaObservadorRecibeSoloLasAlarmasDeSusCircuitos() {
        AlarmaSujeto sujeto = new AlarmaSujeto(null);
        ObservadorDePrueba norte = new ObservadorDePrueba("MT-01");
        ObservadorDePrueba sur = new ObservadorDePrueba("MT-02");
        ObservadorDePrueba todos = new ObservadorDePrueba();
        sujeto.attach(norte);
        sujeto.attach(sur);
        sujeto.attach(todos);

        sujeto.notifyObservers(aviso(1, "MT-01"));
        sujeto.notifyObservers(aviso(2, "MT-02"));

        assertEquals(List.of(1L), norte.recibidas);
        assertEquals(List.of(2L), sur.recibidas);
        assertEquals(List.of(1L, 2L), todos.recibidas);
    }

    @Test
    void detachDejaDeAvisar() {
        AlarmaSujeto sujeto = new AlarmaSujeto(null);
        ObservadorDePrueba op = new ObservadorDePrueba();
        sujeto.attach(op);
        sujeto.detach(op);

        sujeto.notifyObservers(aviso(1, "MT-01"));

        assertEquals(List.of(), op.recibidas);
        assertEquals(0, sujeto.cantidadObservadores());
    }

    @Test
    void unObservadorQueYaNoRespondeSeQuitaSolo() {
        AlarmaSujeto sujeto = new AlarmaSujeto(null);
        List<ObservadorDePrueba> sesiones = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            ObservadorDePrueba s = new ObservadorDePrueba();
            sesiones.add(s);
            sujeto.attach(s);
        }
        sesiones.subList(0, 10).forEach(s -> s.conectado = false);

        sujeto.notifyObservers(aviso(1, "MT-01"));

        assertEquals(20, sujeto.cantidadObservadores());
        assertEquals(20, sesiones.stream().filter(s -> s.recibidas.contains(1L)).count());
    }

    /** D-30: solo se notifican las alarmas por encima de la marca ya vista, en orden de id. */
    @Test
    void revisarNuevasSoloAvisaLasAlarmasPorEncimaDeLaMarcaYEnOrden() {
        RepositorioAlarmas repo = mock(RepositorioAlarmas.class);
        // porEstado devuelve DESC por creada_en/id, igual que la consulta real.
        when(repo.porEstado(eq(EstadoAlarma.NUEVA), any(Integer.class)))
                .thenReturn(List.of(registrada(3, "MT-01"), registrada(2, "MT-02"), registrada(1, "MT-01")));
        AlarmaSujeto sujeto = new AlarmaSujeto(repo);
        ObservadorDePrueba todos = new ObservadorDePrueba();
        sujeto.attach(todos);

        sujeto.revisarNuevas();

        assertEquals(List.of(1L, 2L, 3L), todos.recibidas, "deben llegar en el orden en que se crearon");
    }

    @Test
    void revisarNuevasNoRepiteLoYaNotificado() {
        RepositorioAlarmas repo = mock(RepositorioAlarmas.class);
        when(repo.porEstado(eq(EstadoAlarma.NUEVA), any(Integer.class)))
                .thenReturn(List.of(registrada(1, "MT-01")))
                .thenReturn(List.of(registrada(2, "MT-01"), registrada(1, "MT-01")));
        AlarmaSujeto sujeto = new AlarmaSujeto(repo);
        ObservadorDePrueba todos = new ObservadorDePrueba();
        sujeto.attach(todos);

        sujeto.revisarNuevas();
        sujeto.revisarNuevas();

        assertEquals(List.of(1L, 2L), todos.recibidas);
    }

    @Test
    void revisarNuevasNoConsultaSiNoHayObservadores() {
        RepositorioAlarmas repo = mock(RepositorioAlarmas.class);
        AlarmaSujeto sujeto = new AlarmaSujeto(repo);

        sujeto.revisarNuevas();

        org.mockito.Mockito.verifyNoInteractions(repo);
    }
}
