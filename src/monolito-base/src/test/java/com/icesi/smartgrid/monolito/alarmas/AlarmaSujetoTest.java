package com.icesi.smartgrid.monolito.alarmas;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Observer de spec 13 §2 sin servidor: attach, detach, filtro por zona y lapsed listeners. */
class AlarmaSujetoTest {

    /** Observador de prueba que guarda lo que recibe (o finge estar desconectado). */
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

    @Test
    void cadaObservadorRecibeSoloLasAlarmasDeSusCircuitos() {
        AlarmaSujeto sujeto = new AlarmaSujeto();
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
        AlarmaSujeto sujeto = new AlarmaSujeto();
        ObservadorDePrueba op = new ObservadorDePrueba();
        sujeto.attach(op);
        sujeto.detach(op);

        sujeto.notifyObservers(aviso(1, "MT-01"));

        assertEquals(List.of(), op.recibidas);
        assertEquals(0, sujeto.cantidadObservadores());
    }

    @Test
    void unObservadorQueYaNoRespondeSeQuitaSolo() {
        // AC-13-2: tras cerrar 10 sesiones el numero de observadores baja en 10 (sin lapsed listeners).
        AlarmaSujeto sujeto = new AlarmaSujeto();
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

    @Test
    void unObservadorQueLanzaUnaExcepcionNoAfectaALosDemasNiAQuienPublica() {
        // Caso real del laboratorio: una conexion SSE cerrada por el cliente hizo que
        // completeWithError lanzara IllegalStateException; subia hasta la ingesta y el
        // dispositivo recibia 503 aunque su critico ya estaba guardado.
        AlarmaSujeto sujeto = new AlarmaSujeto();
        IObs roto = new IObs() {
            @Override
            public boolean update(AvisoAlarma aviso) {
                throw new IllegalStateException("AsyncContext after an error had occurred");
            }

            @Override
            public boolean interesadoEn(String circuitoId) {
                return true;
            }
        };
        ObservadorDePrueba sano = new ObservadorDePrueba();
        sujeto.attach(roto);
        sujeto.attach(sano);

        sujeto.notifyObservers(aviso(1, "MT-01"));   // no debe lanzar

        assertEquals(List.of(1L), sano.recibidas);
        assertEquals(1, sujeto.cantidadObservadores(), "el roto se quito");
    }

    @Test
    void unObservadorDeOtraZonaNoSeQuitaAunqueEsteDesconectado() {
        // Solo se le escribe (y se descubre que esta caido) cuando hay una alarma de su zona.
        AlarmaSujeto sujeto = new AlarmaSujeto();
        ObservadorDePrueba sur = new ObservadorDePrueba("MT-02");
        sur.conectado = false;
        sujeto.attach(sur);

        sujeto.notifyObservers(aviso(1, "MT-01"));
        assertEquals(1, sujeto.cantidadObservadores());

        sujeto.notifyObservers(aviso(2, "MT-02"));
        assertEquals(0, sujeto.cantidadObservadores());
    }
}
