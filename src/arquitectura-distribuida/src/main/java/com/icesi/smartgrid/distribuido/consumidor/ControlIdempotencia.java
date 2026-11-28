package com.icesi.smartgrid.distribuido.consumidor;

import com.icesi.smartgrid.distribuido.contrato.LecturaValidada;
import com.icesi.smartgrid.nucleo.persistencia.EjecutorSql;
import com.icesi.smartgrid.nucleo.persistencia.RepositorioAlarmas.AlarmaRegistrada;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reliable Messaging (Sesion 27; 13 §6), participante {@code ReliableMessagingDestination}: el
 * {@code control-idempotencia} del consumidor-datagramas (nombre del Deployment.pdf), con
 * {@code inbox_critico} como {@code PersistentStore} del destino.
 *
 * <p>Paso 3 de 13 §6: si el critico es nuevo (no esta en el inbox) se registra y se procesa
 * (lectura, evento, estado, alarma) en la MISMA transaccion; si ya estaba, se ignora y se
 * responde exito igual. Asi el reenvio del emisor (At-Least-Once) no duplica la alarma:
 * Exactly-Once en efecto (AC-13-6). Solo cuando esto vuelve sin excepcion, el emisor marca su
 * outbox como CONFIRMADO.</p>
 */
public class ControlIdempotencia {

    private static final String REGISTRAR_EN_INBOX =
            "INSERT INTO inbox_critico (meter_id, ts, event_code) VALUES (?, ?, ?) ON CONFLICT DO NOTHING";

    private final PersistenciaConsumidor persistencia;
    private final AtomicLong nuevos = new AtomicLong();
    private final AtomicLong duplicados = new AtomicLong();

    public ControlIdempotencia(PersistenciaConsumidor persistencia) {
        this.persistencia = persistencia;
    }

    /**
     * @return la alarma creada si el critico era nuevo; vacio si ya se habia procesado
     *         (reenvio) o si no genero alarma nueva
     */
    public Optional<AlarmaRegistrada> recibir(LecturaValidada critico) {
        EjecutorSql sql = persistencia.sql();
        return sql.enTransaccion(() -> {
            int registrado = sql.actualizar(REGISTRAR_EN_INBOX, s -> {
                s.setString(1, critico.datagrama.meterId);
                EjecutorSql.asignarInstante(s, 2, Instant.parse(critico.datagrama.timestamp));
                s.setString(3, critico.datagrama.eventCode);
            });
            if (registrado == 0) {
                duplicados.incrementAndGet();
                return Optional.<AlarmaRegistrada>empty();
            }
            nuevos.incrementAndGet();
            return persistencia.guardarCritico(critico);
        });
    }

    public long nuevos() {
        return nuevos.get();
    }

    public long duplicados() {
        return duplicados.get();
    }
}
