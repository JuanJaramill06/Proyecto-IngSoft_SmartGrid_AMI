-- =============================================================================
-- Smart Grid AMI - esquema PostgreSQL 16 (docs/specs/03-base-de-datos.md)
--
-- AC-03-1: este script crea todo desde cero sin errores. Se monta en
-- /docker-entrypoint-initdb.d de la imagen postgres:16, que lo ejecuta una sola
-- vez al crear el volumen (con psql -v ON_ERROR_STOP=1, se detiene en el primer
-- error). Es el mismo esquema para monolito y distribuido. Solo usa SQL estandar,
-- sin metacomandos de psql, para poder ejecutarlo tambien desde pruebas JDBC.
--
-- Convenciones:
--   * Marcas de tiempo en TIMESTAMPTZ y sesion en UTC (RNF-05). El dominio usa
--     java.time.Instant (nucleo/dominio/Datagrama), que se mapea 1:1.
--   * Identificadores como TEXT con el formato del contrato (spec 01).
--   * Sin ORM: los repositorios de nucleo/persistencia usan JDBC directo.
-- =============================================================================

SET client_encoding = 'UTF8';
SET timezone = 'UTC';

-- pgcrypto: solo para que los scripts de operacion (scripts/crear-usuario.sh) puedan crear el
-- primer ADMIN con un hash BCrypt real via psql (crypt(clave, gen_salt('bf'))), sin depender de
-- un endpoint HTTP que a su vez ya exige sesion (RF-31, D-32). La aplicacion NUNCA usa esta
-- extension: el hash lo calcula BCryptPasswordEncoder en servidor-aplicacion/monolito-base.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- -----------------------------------------------------------------------------
-- 1. Topologia de la red (CUC "Cargar listado red", RF-09)
--    circuito 1..* transformador 1..* medidor
--    Se carga con COPY (ver db/cargas/), por eso no hay columnas autogeneradas.
-- -----------------------------------------------------------------------------

CREATE TABLE circuito (
    id      TEXT PRIMARY KEY,
    nombre  TEXT NOT NULL,
    zona    TEXT NOT NULL
);

CREATE TABLE transformador (
    id           TEXT PRIMARY KEY CHECK (id ~ '^T-\d{3}$'),
    nombre       TEXT NOT NULL,
    circuito_id  TEXT NOT NULL REFERENCES circuito (id),
    lat          DOUBLE PRECISION CHECK (lat BETWEEN -90 AND 90),
    lon          DOUBLE PRECISION CHECK (lon BETWEEN -180 AND 180),
    zona         TEXT NOT NULL
);

-- Solo medidores fijos: SM-xxxx y MACRO-T-xxx. Las terminales de campo (TERM-xxx)
-- no tienen transformador propio y no se registran aqui (spec 01).
CREATE TABLE medidor (
    id              TEXT PRIMARY KEY
                    CHECK (id ~ '^SM-\d{4}$' OR id ~ '^MACRO-T-\d{3}$'),
    transformer_id  TEXT NOT NULL REFERENCES transformador (id),
    es_macro        BOOLEAN NOT NULL,
    CONSTRAINT medidor_macro_coherente CHECK (es_macro = (id LIKE 'MACRO-T-%'))
);

-- Un transformador tiene a lo sumo un macromedidor (el balance de spec 06 lo asume).
CREATE UNIQUE INDEX medidor_un_macro_por_transformador
    ON medidor (transformer_id) WHERE es_macro;

-- Consultas del analisis: medidores de un transformador.
CREATE INDEX medidor_por_transformador ON medidor (transformer_id);
CREATE INDEX transformador_por_circuito ON transformador (circuito_id);

-- -----------------------------------------------------------------------------
-- 2. Catalogo de eventos (spec 01, CUC "Administrar lista de eventos", RF-33)
--    Es la fuente de nucleo/dominio/CatalogoEventos: cada servicio lo lee al
--    arrancar y al recibir un cambio, sin reiniciar.
-- -----------------------------------------------------------------------------

CREATE TABLE catalogo_evento (
    codigo       TEXT PRIMARY KEY CHECK (codigo ~ '^[A-Z][A-Z0-9_]*$'),
    descripcion  TEXT NOT NULL,
    es_critico   BOOLEAN NOT NULL DEFAULT FALSE,
    activo       BOOLEAN NOT NULL DEFAULT TRUE,
    -- Mismo invariante que CatalogoEventos.de(): todo critico esta activo.
    CONSTRAINT catalogo_critico_activo CHECK (activo OR NOT es_critico),
    -- NORMAL es la lectura ordinaria: siempre activa y nunca critica.
    CONSTRAINT catalogo_normal_fijo CHECK (codigo <> 'NORMAL' OR (activo AND NOT es_critico))
);

-- Valores iniciales = CatalogoEventos.porDefecto() (EVENTOS_POR_DEFECTO / CRITICOS_POR_DEFECTO).
INSERT INTO catalogo_evento (codigo, descripcion, es_critico) VALUES
    ('NORMAL',       'Lectura ordinaria sin evento',                    FALSE),
    ('VOLTAGE_SAG',  'Caida de tension',                                FALSE),
    ('OVERLOAD',     'Sobrecarga del transformador (solo macromedidor)', TRUE),
    ('TAMPER_ALARM', 'Manipulacion del medidor (posible hurto)',        TRUE),
    ('LAST_GASP',    'Ultimo aviso antes de perder alimentacion',       TRUE);

-- -----------------------------------------------------------------------------
-- 3. Serie de tiempo de lecturas (CUC "Persistir datagramas", RF-02, RF-06, RF-08)
--    Particionada por RANGE de ts, una particion por mes de 2025 (D-06): cada
--    tarea del analisis y cada carga mensual toca una sola particion.
--    RF-08: el unico indice es la PK; el HDD penaliza indices extra en la carga.
--    Sin FK ni CHECK: el Validador (nucleo) ya filtra cada datagrama y una FK
--    por fila sobre ~757 M lecturas encareceria la carga sin aportar nada.
--    Las columnas usan los nombres del contrato JSON (spec 01), no los del CSV.
-- -----------------------------------------------------------------------------

CREATE TABLE lectura (
    meter_id        TEXT             NOT NULL,
    transformer_id  TEXT             NOT NULL,
    ts              TIMESTAMPTZ      NOT NULL,
    voltage_rms     DOUBLE PRECISION NOT NULL,
    active_power    DOUBLE PRECISION NOT NULL,
    cumulative_kwh  DOUBLE PRECISION NOT NULL,
    event_code      TEXT             NOT NULL,
    -- RF-02: idempotencia; los repositorios insertan con ON CONFLICT DO NOTHING.
    PRIMARY KEY (meter_id, ts)
) PARTITION BY RANGE (ts);

CREATE TABLE lectura_2025_01 PARTITION OF lectura FOR VALUES FROM ('2025-01-01 00:00:00+00') TO ('2025-02-01 00:00:00+00');
CREATE TABLE lectura_2025_02 PARTITION OF lectura FOR VALUES FROM ('2025-02-01 00:00:00+00') TO ('2025-03-01 00:00:00+00');
CREATE TABLE lectura_2025_03 PARTITION OF lectura FOR VALUES FROM ('2025-03-01 00:00:00+00') TO ('2025-04-01 00:00:00+00');
CREATE TABLE lectura_2025_04 PARTITION OF lectura FOR VALUES FROM ('2025-04-01 00:00:00+00') TO ('2025-05-01 00:00:00+00');
CREATE TABLE lectura_2025_05 PARTITION OF lectura FOR VALUES FROM ('2025-05-01 00:00:00+00') TO ('2025-06-01 00:00:00+00');
CREATE TABLE lectura_2025_06 PARTITION OF lectura FOR VALUES FROM ('2025-06-01 00:00:00+00') TO ('2025-07-01 00:00:00+00');
CREATE TABLE lectura_2025_07 PARTITION OF lectura FOR VALUES FROM ('2025-07-01 00:00:00+00') TO ('2025-08-01 00:00:00+00');
CREATE TABLE lectura_2025_08 PARTITION OF lectura FOR VALUES FROM ('2025-08-01 00:00:00+00') TO ('2025-09-01 00:00:00+00');
CREATE TABLE lectura_2025_09 PARTITION OF lectura FOR VALUES FROM ('2025-09-01 00:00:00+00') TO ('2025-10-01 00:00:00+00');
CREATE TABLE lectura_2025_10 PARTITION OF lectura FOR VALUES FROM ('2025-10-01 00:00:00+00') TO ('2025-11-01 00:00:00+00');
CREATE TABLE lectura_2025_11 PARTITION OF lectura FOR VALUES FROM ('2025-11-01 00:00:00+00') TO ('2025-12-01 00:00:00+00');
CREATE TABLE lectura_2025_12 PARTITION OF lectura FOR VALUES FROM ('2025-12-01 00:00:00+00') TO ('2026-01-01 00:00:00+00');

-- Lecturas fuera de 2025 (p. ej. datos sinteticos del simulador con la fecha
-- actual): sin esta particion el INSERT fallaria. El analisis anual no la lee.
CREATE TABLE lectura_fuera_de_rango PARTITION OF lectura DEFAULT;

-- -----------------------------------------------------------------------------
-- 3b. Dead-letter real (13 §5, RF-30b): topic.lecturas.dlq de IceStorm no sirve
--     como dead-letter durable (IceStorm descarta lo publicado en un topico sin
--     suscriptor); el consumidor inserta aqui directamente lo que no pudo guardar
--     ni reintentando de a una, para revisarlo despues sin depender de que algo
--     este escuchando el topico en ese instante.
-- -----------------------------------------------------------------------------

CREATE TABLE lectura_descartada (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id       TEXT        NOT NULL,
    ts             TEXT        NOT NULL,
    motivo         TEXT        NOT NULL,
    payload        JSONB       NOT NULL,
    descartado_en  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- 4. Eventos (CUC "Registrar evento" / "Persistir eventos", RF-34)
--    Solo eventos distintos de NORMAL, de telemetria, terminales o cuadrillas.
-- -----------------------------------------------------------------------------

CREATE TABLE evento (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id        TEXT        NOT NULL,
    transformer_id  TEXT        NOT NULL REFERENCES transformador (id),
    ts              TIMESTAMPTZ NOT NULL,
    event_code      TEXT        NOT NULL REFERENCES catalogo_evento (codigo),
    origen          TEXT        NOT NULL CHECK (origen IN ('TELEMETRIA', 'TERMINAL', 'CUADRILLA')),
    descripcion     TEXT,
    CONSTRAINT evento_no_normal CHECK (event_code <> 'NORMAL'),
    -- Un reintento del mismo evento no lo duplica (ON CONFLICT DO NOTHING).
    CONSTRAINT evento_unico UNIQUE (meter_id, ts, event_code, origen)
);

CREATE INDEX evento_por_transformador ON evento (transformer_id, ts);

-- -----------------------------------------------------------------------------
-- 5. Estado de la red (CUC "Actualizar estado", RF-35b)
--    Una fila por entidad; se actualiza con upsert al llegar datagramas y alarmas.
--    Alimenta el panel por zona y el mapa.
-- -----------------------------------------------------------------------------

CREATE TABLE estado_red (
    entidad_tipo  TEXT        NOT NULL CHECK (entidad_tipo IN ('MEDIDOR', 'TRANSFORMADOR', 'CIRCUITO')),
    entidad_id    TEXT        NOT NULL,
    estado        TEXT        NOT NULL CHECK (estado IN ('NORMAL', 'ALERTA', 'CRITICO')),
    ultimo_ts     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (entidad_tipo, entidad_id)
);

-- -----------------------------------------------------------------------------
-- 6. Alarmas (CUC "Registrar alarma" / "Persistir alarma" / "Atender alarma", RF-11)
--    Mismas reglas que nucleo/dominio/Alarma: NUEVA sin atendida_por,
--    ATENDIDA con atendida_por.
-- -----------------------------------------------------------------------------

CREATE TABLE alarma (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id        TEXT        NOT NULL,
    transformer_id  TEXT        NOT NULL REFERENCES transformador (id),
    ts              TIMESTAMPTZ NOT NULL,
    event_code      TEXT        NOT NULL REFERENCES catalogo_evento (codigo),
    -- Ciclo de vida (R15, CUC S-05): NUEVA (registrada y notificada) -> ATENDIDA -> NORMALIZADA.
    estado          TEXT        NOT NULL DEFAULT 'NUEVA' CHECK (estado IN ('NUEVA', 'ATENDIDA', 'NORMALIZADA')),
    atendida_por    TEXT,
    atendida_en     TIMESTAMPTZ,
    normalizada_en  TIMESTAMPTZ,
    -- Cuando el sistema la registro; ts -> creada_en es la latencia de la alarma (09).
    creada_en       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT alarma_atencion_coherente CHECK (
        (estado = 'NUEVA'       AND atendida_por IS NULL     AND atendida_en IS NULL     AND normalizada_en IS NULL) OR
        (estado = 'ATENDIDA'    AND atendida_por IS NOT NULL AND atendida_en IS NOT NULL AND normalizada_en IS NULL) OR
        (estado = 'NORMALIZADA' AND atendida_por IS NOT NULL AND atendida_en IS NOT NULL AND normalizada_en IS NOT NULL)),
    -- AC-13-6: un critico reenviado nunca duplica la alarma (ON CONFLICT DO NOTHING).
    CONSTRAINT alarma_unica UNIQUE (meter_id, ts, event_code)
);

-- GET /api/alarmas?estado=NUEVA: solo las pendientes, que son pocas.
CREATE INDEX alarma_nuevas ON alarma (creada_en) WHERE estado = 'NUEVA';

-- -----------------------------------------------------------------------------
-- 7. Reliable Messaging de criticos (spec 13 §6, D-18)
--    outbox_critico vive del lado del emisor (receptor): se escribe ANTES de
--    enviar y se purga al confirmar. inbox_critico vive del lado del destino
--    (consumidor): deduplica para lograr Exactly-Once en efecto.
-- -----------------------------------------------------------------------------

CREATE TABLE outbox_critico (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id    TEXT        NOT NULL,
    ts          TIMESTAMPTZ NOT NULL,
    event_code  TEXT        NOT NULL,
    payload     JSONB       NOT NULL,
    estado      TEXT        NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE', 'CONFIRMADO')),
    intentos    INTEGER     NOT NULL DEFAULT 0 CHECK (intentos >= 0),
    creado_en   TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Primer salto (13 §6): el reintento del dispositivo no crea otra entrada.
    CONSTRAINT outbox_unico UNIQUE (meter_id, ts, event_code)
);

-- El reintento periodico solo recorre lo que falta confirmar.
CREATE INDEX outbox_pendientes ON outbox_critico (creado_en) WHERE estado = 'PENDIENTE';

CREATE TABLE inbox_critico (
    meter_id     TEXT        NOT NULL,
    ts           TIMESTAMPTZ NOT NULL,
    event_code   TEXT        NOT NULL,
    recibido_en  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (meter_id, ts, event_code)
);

-- -----------------------------------------------------------------------------
-- 8. Bitacora de cargas historicas (CUC "Cargar historicos", RF-09b, AC-03-4)
--    Una fila por archivo (o por mes del archivo) cargado.
-- -----------------------------------------------------------------------------

CREATE TABLE carga_historica (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    archivo            TEXT        NOT NULL,
    mes                SMALLINT    CHECK (mes BETWEEN 1 AND 12),   -- NULL = archivo completo
    estado             TEXT        NOT NULL DEFAULT 'EN_CURSO'
                                   CHECK (estado IN ('EN_CURSO', 'COMPLETADA', 'FALLIDA')),
    filas_ok           BIGINT      NOT NULL DEFAULT 0 CHECK (filas_ok >= 0),
    filas_descartadas  BIGINT      NOT NULL DEFAULT 0 CHECK (filas_descartadas >= 0),
    inicio             TIMESTAMPTZ NOT NULL DEFAULT now(),
    fin                TIMESTAMPTZ,
    -- Solo una carga en curso no tiene fin.
    CONSTRAINT carga_fin_coherente CHECK ((estado = 'EN_CURSO') = (fin IS NULL)),
    CONSTRAINT carga_fin_posterior CHECK (fin IS NULL OR fin >= inicio)
);

-- -----------------------------------------------------------------------------
-- 9. Seguridad (CUC "Iniciar sesion", "Administrar roles, usuarios y permisos",
--    RF-31, RF-35e, QAW-3 de 13 §1)
--    Los roles son una tabla (no un enum) para que /api/roles pueda administrarlos;
--    ADMIN, OPERADOR y ANALISTA vienen sembrados. No se siembra ningun usuario:
--    sin secretos en el repo (RNF-02), el primer ADMIN lo crea un script con su
--    clave en una variable de entorno.
-- -----------------------------------------------------------------------------

CREATE TABLE rol (
    codigo       TEXT PRIMARY KEY CHECK (codigo ~ '^[A-Z][A-Z_]*$'),
    descripcion  TEXT NOT NULL
);

INSERT INTO rol (codigo, descripcion) VALUES
    ('ADMIN',    'Administra usuarios, roles, catalogo, zonas y cargas'),
    ('OPERADOR', 'Monitorea y atiende alarmas de sus zonas asignadas'),
    ('ANALISTA', 'Ejecuta y consulta el balance de energia');

CREATE TABLE usuario (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre             TEXT        NOT NULL UNIQUE,
    -- RF-31: solo el hash BCrypt ($2a$/$2b$/$2y$), nunca la clave.
    hash_clave         TEXT        NOT NULL CHECK (hash_clave ~ '^\$2[aby]\$\d{2}\$.{53}$'),
    rol                TEXT        NOT NULL REFERENCES rol (codigo),
    activo             BOOLEAN     NOT NULL DEFAULT TRUE,
    -- QAW-3: al 5.o intento fallido consecutivo se bloquea la cuenta.
    intentos_fallidos  SMALLINT    NOT NULL DEFAULT 0 CHECK (intentos_fallidos BETWEEN 0 AND 5),
    bloqueado_en       TIMESTAMPTZ
);

CREATE TABLE permiso (
    codigo       TEXT PRIMARY KEY CHECK (codigo ~ '^[A-Z][A-Z_]*$'),
    descripcion  TEXT NOT NULL
);

-- Un permiso por grupo de endpoints de la tabla de spec 08.
INSERT INTO permiso (codigo, descripcion) VALUES
    ('ALARMAS_CONSULTAR',      'GET /api/alarmas y /api/alarmas/stream'),
    ('ALARMAS_ATENDER',        'PATCH /api/alarmas/{id}'),
    ('ESTADO_RED_CONSULTAR',   'GET /api/estado, /api/mapa/transformadores, /api/zonas/asignadas, /api/circuitos/{id}'),
    ('ASIGNACION_CONSULTAR',   'GET /api/asignaciones/mia'),
    ('ASIGNACION_ADMINISTRAR', 'PUT /api/asignaciones'),
    ('USUARIOS_ADMINISTRAR',   '/api/usuarios, /api/roles, /api/permisos'),
    ('CATALOGO_ADMINISTRAR',   '/api/catalogo-eventos'),
    ('CARGAS_EJECUTAR',        '/api/admin/carga/listado-red y /api/admin/carga/historicos'),
    ('LECTURAS_CONSULTAR',     'GET /api/transformadores/{id}/lecturas'),
    ('BALANCE_EJECUTAR',       'POST /api/balance/ejecutar'),
    ('BALANCE_CONSULTAR',      'GET /api/balance/resultados');

CREATE TABLE rol_permiso (
    rol      TEXT NOT NULL REFERENCES rol (codigo) ON DELETE CASCADE,
    permiso  TEXT NOT NULL REFERENCES permiso (codigo) ON DELETE CASCADE,
    PRIMARY KEY (rol, permiso)
);

-- Matriz inicial = columna "Rol" de la tabla de endpoints de spec 08 (AC-08-1).
INSERT INTO rol_permiso (rol, permiso) VALUES
    ('OPERADOR', 'ALARMAS_CONSULTAR'),
    ('OPERADOR', 'ALARMAS_ATENDER'),
    ('OPERADOR', 'ESTADO_RED_CONSULTAR'),
    ('OPERADOR', 'ASIGNACION_CONSULTAR'),
    ('ADMIN',    'ASIGNACION_ADMINISTRAR'),
    ('ADMIN',    'USUARIOS_ADMINISTRAR'),
    ('ADMIN',    'CATALOGO_ADMINISTRAR'),
    ('ADMIN',    'CARGAS_EJECUTAR'),
    ('ANALISTA', 'LECTURAS_CONSULTAR'),
    ('ANALISTA', 'BALANCE_EJECUTAR'),
    ('ANALISTA', 'BALANCE_CONSULTAR');

-- CUC "Asignar circuitos y zonas": de aqui sale la zona de cada operador y a
-- quien se notifica cada alarma (RF-28b).
CREATE TABLE asignacion_zona (
    usuario_id   BIGINT NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
    circuito_id  TEXT   NOT NULL REFERENCES circuito (id),
    zona         TEXT   NOT NULL,
    PRIMARY KEY (usuario_id, circuito_id)
);

-- "Que operadores reciben una alarma de este circuito" (Observer por zona).
CREATE INDEX asignacion_por_circuito ON asignacion_zona (circuito_id);

-- -----------------------------------------------------------------------------
-- 10. Resultados del balance (spec 06, RF-20, RF-24)
--     mes 1..12 de 2025, igual que nucleo/dominio/ResultadoBalance.
-- -----------------------------------------------------------------------------

CREATE TABLE balance_mensual (
    transformer_id     TEXT             NOT NULL REFERENCES transformador (id),
    mes                SMALLINT         NOT NULL CHECK (mes BETWEEN 1 AND 12),
    energia_macro      DOUBLE PRECISION NOT NULL,
    energia_medidores  DOUBLE PRECISION NOT NULL,
    perdida_kwh        DOUBLE PRECISION NOT NULL,
    perdida_pct        DOUBLE PRECISION NOT NULL,
    clase              TEXT             NOT NULL CHECK (clase IN ('NORMAL', 'ALTO_RIESGO')),
    calculado_en       TIMESTAMPTZ      NOT NULL DEFAULT now(),
    PRIMARY KEY (transformer_id, mes)
);

CREATE TABLE balance_circuito_mensual (
    circuito_id        TEXT             NOT NULL REFERENCES circuito (id),
    mes                SMALLINT         NOT NULL CHECK (mes BETWEEN 1 AND 12),
    energia_macro      DOUBLE PRECISION NOT NULL,
    energia_medidores  DOUBLE PRECISION NOT NULL,
    perdida_kwh        DOUBLE PRECISION NOT NULL,
    perdida_pct        DOUBLE PRECISION NOT NULL,
    clase              TEXT             NOT NULL CHECK (clase IN ('NORMAL', 'ALTO_RIESGO')),
    calculado_en       TIMESTAMPTZ      NOT NULL DEFAULT now(),
    PRIMARY KEY (circuito_id, mes)
);

-- Fuga o hurto continuo (D-13): ALTO_RIESGO en >= 3 meses consecutivos.
-- Una fila por racha (CalculadorBalance.esCriticoContinuo).
CREATE TABLE hallazgo_critico (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entidad_tipo        TEXT        NOT NULL CHECK (entidad_tipo IN ('TRANSFORMADOR', 'CIRCUITO')),
    entidad_id          TEXT        NOT NULL,
    mes_inicio          SMALLINT    NOT NULL CHECK (mes_inicio BETWEEN 1 AND 12),
    mes_fin             SMALLINT    NOT NULL CHECK (mes_fin BETWEEN 1 AND 12),
    meses_consecutivos  SMALLINT    GENERATED ALWAYS AS (mes_fin - mes_inicio + 1) STORED,
    perdida_pct_media   DOUBLE PRECISION,
    detectado_en        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT hallazgo_racha_minima CHECK (mes_fin - mes_inicio + 1 >= 3),
    CONSTRAINT hallazgo_unico UNIQUE (entidad_tipo, entidad_id, mes_inicio)
);
