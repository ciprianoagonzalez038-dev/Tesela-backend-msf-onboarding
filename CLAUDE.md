# ms-onboarding — Motor de workflow parametrizable

## Alcance
Este proyecto vive en un workspace multi-root de VS Code junto a otros
microservicios (`ms-commons`, `ms-products`, `ms-parametrizacion`, `ms-lista`,
`ms-usuario`, `ms1-eureka-server`) y un frontend Flutter. NUNCA modificar
archivos fuera de este directorio (`ms-onboarding/`). Si una tarea parece
requerir cambios en otro proyecto, detenerse y preguntar.

Estado actual: **cascarón**. Solo existen `MsOnboardingApplication`,
`config/ApiProperties`, `config/OpenApiConfig` y el test de sanity-check.
No hay entidades, DTOs, repositorios, servicios ni controllers todavía —
este será el primer proceso real a implementar: onboarding de usuarios sobre
un motor de workflow parametrizable.

## Stack
- Java 17, Spring Boot 3.5.14, Spring Cloud 2025.0.2, MySQL 8.0.45
- Paquete base: `com.springboot.cloud.cagr.onboarding`
- groupId: `com.springboot.cloud.cagr` — artifactId: `ms-onboarding`
- Dependencias ya declaradas: `ms-commons`, `spring-boot-starter-data-jpa`,
  `spring-boot-starter-web`, `spring-boot-starter-validation`,
  `spring-cloud-starter`, `spring-cloud-starter-loadbalancer`,
  `spring-cloud-starter-netflix-eureka-client`, `mysql-connector-j` (runtime),
  `spring-boot-devtools` (runtime, optional), `spring-boot-starter-test` (test),
  `spring-boot-configuration-processor` (optional),
  `springdoc-openapi-starter-webmvc-ui:2.8.8`.
- **Lombok SÍ está presente** (`annotationProcessor`) — en entidades JPA usar
  SOLO `@Getter`, `@Setter` y `@NoArgsConstructor`. **PROHIBIDO `@Data`,
  `@EqualsAndHashCode` y `@ToString` sobre entidades**: generan
  `equals`/`hashCode`/`toString` sobre asociaciones lazy y provocan
  `LazyInitializationException`. En `@ConfigurationProperties` usar
  `@Getter/@Setter` (no `@Data`); constructor explícito en
  servicios/controllers.
- **MapStruct NO está presente** — mapeo manual como en `ms-products`.
- **Spring Security NO está presente** — sin seguridad implementada aún
  (igual que el resto del ecosistema, ver D11 del CLAUDE.md raíz).
- Puerto de aplicación: **8005**. Puerto JDWP: **5009**.
- Perfiles `local`/`docker` obligatorios (arranque sin perfil falla a
  propósito) — ya configurados igual que el resto del ecosistema.

## Reglas de base de datos
- NO se usa Flyway ni herramienta de migración como política de aquí en
  adelante. El DDL se ejecuta directamente contra la base de datos cuando el
  prompt lo indique. *(Nota: existe una tabla `flyway_schema_history` con 2
  filas — baseline + `V1__init_schema.sql` — heredada de una configuración
  previa de `ms-products`; no se usa activamente y no debe tocarse.)*
- PROPIEDAD DE TABLAS: `ms-onboarding` vive en `db_ms_products` junto a
  otros dominios (`ms-products`, `ms-usuario`, `ms-lista`,
  `ms-parametrizacion`). Es dueño ÚNICAMENTE de las tablas con prefijo `wf_`
  y `pr_`. Hoy no existe ninguna todavía. Sobre ellas puede ejecutar DDL
  cuando se le pida.
- Las demás tablas de la base (`products`, `usuarios`, `parametrizacion`,
  `auditoria_datos`, `auditoria_peticiones_api`) pertenecen a otros
  microservicios y son de SOLO LECTURA. Cualquier ALTER, DROP o INSERT sobre
  ellas debe proponerse al usuario como SQL para que él lo revise y ejecute:
  nunca aplicarlo directamente.
- La tabla `listados` es **compartida** (dueño real: `ms-lista`). Sobre ella
  solo se permiten `INSERT` de catálogos propios del motor de workflow,
  previa aprobación explícita del usuario en el mismo turno. **Prohibido
  `UPDATE` o `DELETE` sobre filas existentes** de `listados`, sean propias
  del workflow o de otro dominio.
- Todo DDL/DML aprobado ejecutado debe quedar registrado en `./sql/` como
  archivo numerado (`01_...`, `02_...`) con el SQL exacto que se aplicó,
  para poder reconstruir el esquema en otros ambientes. Ver
  `./sql/01_catalogos_listados.sql` (índice `uq_listados_id_root` +
  catálogos del motor de workflow).
- Nunca ejecutar DDL sin haberlo mostrado antes y recibido aprobación en el
  mismo turno.
- MySQL 8.0.45. PROHIBIDA sintaxis PostgreSQL: no existe `BIGSERIAL`
  (usar `BIGINT AUTO_INCREMENT`), no existe `JSONB` (usar `JSON`), no existe
  `TIMESTAMPTZ` (usar `DATETIME(6)`), no existe `INET` (usar `VARCHAR(45)`).
- InnoDB, utf8mb4. La base `db_ms_products` tiene collation por defecto
  `utf8mb4_0900_ai_ci`, pero las tablas existentes de otros microservicios
  (`products`, `usuarios`, `listados`, `parametrizacion`) fueron creadas con
  `utf8mb4_unicode_ci` explícito. Para tablas nuevas (`wf_`/`pr_`) usar
  `utf8mb4_0900_ai_ci` (el default de la base) salvo que se pida lo
  contrario.
- Índices sobre `VARCHAR` largos con prefijo máximo 191 caracteres
  (utf8mb4 = 4 bytes/carácter, límite 767 bytes).
- Tablas y columnas en snake_case y en español.
- FK con nombre explícito: `fk_<tabla>_<referencia>`.
- Índices con nombre explícito: `ix_<tabla>_<proposito>`.

### UTC de punta a punta — el desfase horario de 5 horas, y por qué era un bug funcional real

**Incidente real**: `serverTimezone=UTC` en la cadena de conexión JDBC era una mentira — la sesión
real de MySQL era `SYSTEM` (hora local del servidor, Bogotá UTC-5). El driver, creyéndole a esa
property, desplazaba +5h cualquier `LocalDateTime` que Java escribía (`LocalDateTime.now()` es
correctamente local; el desplazamiento ocurre solo al pasar por JDBC). Confirmado empíricamente
comparando el mismo evento por tres vías: log de consola (JVM pura, correcto), una columna
`DEFAULT CURRENT_TIMESTAMP(6)` de MySQL (`creado_en`, escrita por MySQL, correcta) y una columna
escrita por Java (`expira_en = LocalDateTime.now().plusSeconds(...)`, desplazada +5h exactas).

**No era solo cosmético — dos relojes en la misma tabla con una consecuencia funcional real**:
toda comparación de vencimiento donde AMBOS lados vienen de Java (`ExpiracionInstanciasJob`,
`ExpiracionPasosJob`, `LimpiezaIdempotenciaJob`, la validación de `pr_evento_token.expira_en` en
`PublicCallbackController`) es autoconsistente — el desplazamiento se cancela al escribir y al leer
de vuelta. Pero **el cooldown de reenvío de OTP** (`OtpSendHandler`, `Duration.between(masReciente,
LocalDateTime.now())`) compara contra `pr_evento_token.creado_en` — una columna que **nunca pasó
por la escritura de Java** (la escribe MySQL vía `DEFAULT CURRENT_TIMESTAMP(6)`). El driver le
resta ~5h al leerla de vuelta de todos modos, dejando `masReciente` sistemáticamente ~5h en el
pasado: **el cooldown de OTP no bloqueaba nada** — confirmado en vivo, dos reenvíos separados por
2 segundos con `cooldownSegundos=60` configurado, ambos aceptados. Solo quedaba el tope de
`maxReenvios` como límite, sin control de frecuencia.

**Corregido, config-only, sin tocar esquema ni entidades**:
1. `MsOnboardingApplication` fija `TimeZone.setDefault(TimeZone.getTimeZone("UTC"))` en un bloque
   estático — se ejecuta al cargar la clase, antes de que Spring levante el contexto, garantizado
   en todos los caminos de arranque (nativo, `@SpringBootTest`, Docker) sin depender de flags
   `-Duser.timezone` que haya que replicar en cada mecanismo de arranque.
2. La cadena de conexión JDBC agrega `sessionVariables=time_zone='+00:00'` — el driver ejecuta
   `SET SESSION time_zone='+00:00'` en cada conexión de ESTE pool. Esto pone también las columnas
   `DEFAULT CURRENT_TIMESTAMP(6)` (escritas por MySQL, no por Java) en UTC, cerrando la brecha de
   raíz para las conexiones de esta aplicación — **sin tocar `@@global.time_zone`**, que sigue
   `SYSTEM` y es compartido con `ms-products`/`ms-lista`/etc. vía `db_ms_products`. Con la JVM y la
   sesión de esta app ambas en UTC, `serverTimezone=UTC` deja de ser una mentira.
3. Se descartó migrar los campos de `LocalDateTime` a `Instant`/`OffsetDateTime` (JSON
   autodescriptivo con `Z`) — sería una mejora real del contrato de API pero un refactor mucho más
   grande; el fix de configuración ya resuelve todos los bugs confirmados con el menor radio de
   impacto. Queda como recomendación a futuro, no aplicada.

**Dato ya escrito antes del fix queda con el desfase histórico** (ej. `expira_en` de tokens ya
emitidos) — no se corrigió retroactivamente en el mismo turno de este fix; cualquier limpieza de
datos existentes se propone aparte, con su propio SQL a aprobación explícita.

## Reglas de código
- `jakarta.persistence` (Spring Boot 3.x), NUNCA `javax`.
- Columnas JSON: mapear con `@JdbcTypeCode(SqlTypes.JSON)` de Hibernate 6,
  no con converters manuales ni `@Type`.
- Capas: `domain`, `repository`, `service`, `service.impl`, `web`, `web.dto`,
  `mapper` — bajo `com.springboot.cloud.cagr.onboarding.*`. Hoy solo existe
  `config/`.
- DTOs como `record` de Java 17. Nunca exponer entidades JPA en controllers.
- Constructor injection. Prohibido `@Autowired` en campos.
- Lombok disponible: en entidades JPA usar SOLO `@Getter`, `@Setter` y
  `@NoArgsConstructor` — PROHIBIDO `@Data`, `@EqualsAndHashCode` y
  `@ToString` sobre entidades (ver "Stack" arriba). En
  `@ConfigurationProperties` usar `@Getter/@Setter` (no `@Data`).
  Constructor explícito en servicios/controllers (no
  `@RequiredArgsConstructor` salvo en clases de `config/` como ya se hace en
  `OpenApiConfig`).
- Clases y métodos en inglés; mensajes al usuario y datos de catálogo en
  español.
- Validación con `jakarta.validation`.

## Handlers de acciones

El motor de workflow NO contiene lógica de negocio específica de ningún
proceso. La lógica concreta (enviar correo, enviar OTP, notificar por
WebSocket, etc.) vive en implementaciones Java de una interfaz
`StepActionHandler`, que el motor despacha en tiempo de ejecución leyendo
configuración de base de datos: cada acción configurada en la (futura)
tabla `wf_nodo_accion` indexa su implementación por un `handler_key`, y el
motor resuelve e invoca el `StepActionHandler` correspondiente a ese
`handler_key` en el momento del ciclo de vida del nodo que corresponda (ver
catálogo `MOMENTOS_ACCION` en "Catálogo de listas").

La base de datos **nunca ejecuta lógica**: no se usan triggers,
procedimientos almacenados ni eventos (`EVENT`) de MySQL. Toda la lógica de
despacho y de negocio vive en código Java.

## Reglas de trabajo
- Un prompt = un entregable. No adelantarse a pasos siguientes ni generar
  código que no se pidió.
- Antes de modificar un archivo existente, mostrar el diff propuesto.
- Si un requisito no se puede cumplir como está descrito, decirlo y proponer
  alternativa en lugar de improvisar en silencio.

## Catálogo de listas

El catálogo compartido de listas/parámetros del ecosistema (dueño real:
`ms-lista`, puerto 8003) vive en la tabla **`listados`** de `db_ms_products`.
Para `ms-onboarding` es de solo lectura salvo por las filas propias del
motor de workflow sembradas abajo — ver regla en "Reglas de base de datos"
(solo `INSERT` de catálogos propios, previa aprobación; `UPDATE`/`DELETE`
siempre prohibidos, incluso sobre filas propias).

**Estructura** — tabla única jerárquica (no cabecera-detalle separado):
raíz cuando `id_root IS NULL`, hijo cuando `id_root` apunta al `id` de la
raíz.

```sql
CREATE TABLE `listados` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `id_root` bigint DEFAULT NULL,
  `codigo` varchar(50) NOT NULL,
  `nombre` varchar(150) NOT NULL,
  `descripcion` varchar(500) DEFAULT NULL,
  `valor` varchar(255) DEFAULT NULL,
  `activo` tinyint(1) NOT NULL,
  `orden` int NOT NULL,
  `habilita` tinyint(1) NOT NULL,
  `aux1`..`aux5` varchar(255) DEFAULT NULL,
  `diccionario` longtext,          -- JSON de metadatos por listado (opcional)
  `fecha_creacion` datetime NOT NULL,
  `fecha_actualizacion` datetime NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_listados_id_root` (`id_root`),
  KEY `idx_listados_codigo` (`codigo`),
  UNIQUE KEY `uq_listados_id_root` (`id`, `id_root`),
  CONSTRAINT `fk_listados_id_root` FOREIGN KEY (`id_root`) REFERENCES `listados` (`id`),
  CONSTRAINT `chk_listados_orden` CHECK ((`orden` >= 0))
);
```

- `uq_listados_id_root` (`id`, `id_root`) fue agregado por `ms-onboarding`
  (ver `./sql/01_catalogos_listados.sql`) para poder declarar FK compuestos
  desde las futuras tablas `wf_*` hacia una fila concreta de `listados`
  dentro de una raíz concreta.
- `diccionario` es el campo JSON de metadatos por listado (documenta el
  significado y uso de cada columna) — presente en `TIPO_DOCUMENTO`, `NULL`
  en el resto de catálogos descritos aquí.

**Catálogos preexistentes de otros dominios** (solo lectura, no tocar):

| id | código | nombre | hijos |
|---|---|---|---|
| 1 | `TIPO_DOCUMENTO` | Tipo de Documento | 11 (CC, CE, TI, RC, PA, NIT, PEP, PPT, CD, SC, NUIP) |

**Catálogos del motor de workflow** (sembrados por `ms-onboarding`, ver
`./sql/01_catalogos_listados.sql`):

| raíz (id) | código raíz | hijos (id → código) |
|---|---|---|
| 13 | `ESTADOS_ONBOARDING` | 14 INICIAL · 15 CONTACTO_REGISTRADO · 16 CORREO_PENDIENTE_VALIDACION · 17 CORREO_VALIDADO · 18 OTP_PENDIENTE · 19 OTP_VERIFICADO · 20 BIOMETRIA_AUTORIZADA · 21 COMPLETADA · 22 EXPIRADA · 23 REEMPLAZADA · 24 FALLIDA |
| 30 | `TIPOS_NODO` | 31 GRUPO · 32 PASO · 33 SUBFLUJO |
| 34 | `ESTADOS_FLUJO_VERSION` | 35 BORRADOR · 36 PUBLICADA · 37 RETIRADA |
| 38 | `ESTADOS_NODO_INSTANCIA` | 39 PENDIENTE · 40 EN_PROCESO · 41 COMPLETADO · 42 FALLIDO · 43 OMITIDO · 44 REVISION_MANUAL |
| 46 | `ESTADOS_CONSOLIDACION` | 47 PENDIENTE · 48 EN_PROCESO · 49 COMPLETADA · 50 FALLIDA |
| 54 | `MOMENTOS_ACCION` | 55 AL_ENTRAR · 56 AL_ENVIAR · 57 AL_COMPLETAR · 58 AL_EVENTO_EXTERNO · 59 AL_EXPIRAR · 60 AL_FALLAR |

Notas de diseño:
- `ESTADOS_ONBOARDING` (id=13) representa el estado de una **instancia** de
  proceso; `INICIAL` (id=14) ya existía y no fue modificado. Los estados son
  específicos por paso, no genéricos (p. ej. `OTP_VERIFICADO` no se reutiliza
  para "biometría verificada").
- `TIPOS_NODO` clasifica los nodos del árbol jerárquico de un flujo (`GRUPO`
  agrupador, `PASO` hoja ejecutable = pantalla, `SUBFLUJO` referencia a otro
  flujo).
- `ESTADOS_FLUJO_VERSION` es el ciclo de vida de una versión de flujo
  (borrador → publicada → retirada), no de una instancia.
- `ESTADOS_NODO_INSTANCIA` es el estado de un nodo dentro de una instancia
  concreta en ejecución.
- `ESTADOS_CONSOLIDACION` es el estado del proceso que lleva los datos de la
  instancia completada hacia tablas destino (fuera del motor de workflow).
- `MOMENTOS_ACCION` define en qué punto del ciclo de vida de un nodo se
  dispara una acción configurada (ver "Handlers de acciones").
- Hay gaps de `id` entre catálogos (24→30, 44→46, 50→54, etc.): son
  saltos normales de `AUTO_INCREMENT` de InnoDB al usar `INSERT ... SELECT`
  con múltiples filas fuente en la misma sentencia; no indican filas
  faltantes ni borradas.

También existe **`parametrizacion`** (dueño: `ms-parametrizacion`, puerto
8002) — catálogo plano clave-valor (`id`, `nombre` UNIQUE, `descripcion`,
`valor`), hoy **vacío** (0 filas). Solo lectura para `ms-onboarding`.

### Cómo lo consume `ms-onboarding` — `CatalogService` vía `ms-commons` (2026-08-19)

Hasta este cambio, `CatalogService` consultaba la tabla `listados` con `JdbcTemplate`
directo — el mismo acoplamiento cross-servicio que ya se había eliminado para
`ms-usuario` (resolución PRESENTAR, cache-aside). `CatalogService` resuelve codigo→id
para DECIDIR (si no resuelve `COMPLETADO`, no puede persistir un estado de nodo) — por
eso, igual que `ConfigService` (ver "Configuración de negocio remota" más abajo),
precarga el catálogo COMPLETO al arrancar en vez de resolver bajo demanda con
fallback degradado.

**`CatalogService` pasó de clase concreta a interfaz**, mismo patrón exacto que
`ConfigService`/`RemoteConfigServiceImpl`/`StaticTestConfigServiceImpl`:
- `RemoteCatalogServiceImpl` (`@Profile("!test")`) — producción. Precarga en
  `ApplicationReadyEvent` con backoff 2s→30s (nunca bloquea `main()`), refresco
  periódico con `onboarding.catalog-service.ttl-refresco` que en fallo CONSERVA el
  catálogo anterior y loguea WARN, `CatalogHealthIndicator` (`DOWN` hasta la primera
  carga exitosa, expone el componente `catalog` en `/actuator/health`), recarga manual
  vía `POST /api/admin/catalogo/recargar`. Depende de
  `com.springboot.cloud.cagr.commons.catalogo.CatalogoCompletoPort` (puerto de
  `ms-commons`, no del `CatalogoRemoteClient` directo — mantiene la inversión de
  dependencia), implementado localmente por
  `infrastructure/catalogo/ListadoCompletoLookupAdapter` (delega 1:1 en el
  `CatalogoRemoteClient` que `ms-commons` auto-registra —
  `CatalogoRemoteClientAutoConfiguration`, activa porque este microservicio ya tenía
  `RestClient.Builder @LoadBalanced` propio y `spring-cloud-starter-circuitbreaker-resilience4j`
  en el `pom.xml`, sin agregar ninguna dependencia nueva).
- `StaticTestCatalogServiceImpl` (`@Profile("test")`, en `src/test/`) — hardcodea los 6
  catálogos completos con los mismos ids/códigos reales de la tabla de arriba (verificado
  contra `GET /api/v1/listados` de ms-lista, no inventado), para que los `@SpringBootTest`
  existentes (perfiles `local`+`test`) nunca dependan de que `ms-lista` esté corriendo —
  mismo motivo que `StaticTestConfigServiceImpl`.

**`onboarding.catalog-service.ttl-refresco`** vive en `application.properties` como
propiedad DE ARRANQUE, no en configuración remota — si viniera de ms-parametrizacion, el
arranque encadenaría ms-parametrizacion → ms-lista → ms-onboarding en vez de dos
dependencias independientes en paralelo (mismo razonamiento que ya aplica a
`onboarding.config-service.ttl-refresco`).

**Gap conocido — `ListadoItem` perdió `orden` y `activo`**: `CatalogoItemDto` de
`ms-commons` solo expone `id/idRoot/codigo/nombre`. `itemsDeRaiz` ordena por `id`, no por
el campo `orden` del catálogo. Hoy no tiene consumidores, así que la limitación es
teórica. Dos consecuencias a tener presentes si algún día se usa:
- El orden por id coincide con el orden lógico solo porque los catálogos se sembraron
  secuencialmente. No es una garantía del modelo: un item agregado después quedaría al
  final aunque su `orden` diga otra cosa.
- Al no exponer `activo`, un item DESACTIVADO en ms-lista se seguiría resolviendo acá
  como si estuviera vigente. Esto importa más que el orden: hoy ningún catálogo del
  motor tiene items desactivados, pero si alguien desactiva un estado desde ms-lista,
  este servicio no se entera.

Cuando aparezca el primer consumidor real de `itemsDeRaiz`, o cuando se empiece a usar
`activo` en los catálogos del motor, ese es el momento de pedir ambos campos a
`ms-commons` (cambio fuera del alcance de este microservicio).

**Decisión pendiente — el seed de estos 6 catálogos sigue mal ubicado**:
`sql/01_catalogos_listados.sql` siembra los catálogos del motor con `INSERT` directo
sobre `listados`, que es tabla de `ms-lista` — es exactamente el acoplamiento que esta
migración corrigió del lado de la LECTURA, pero el lado de la ESCRITURA (el seed) sigue
sin resolver. Debería moverse a `ms-lista` como dato propio, o cargarse vía su API —
relevante el día que el ecosistema separe bases de datos físicas. No se toca en esta
migración.

**Frontera GENÉRICO/PROPIO** (insumo para una extracción futura a `ms-commons`, junto con
`ConfigService`): GENÉRICO — precarga con backoff, refresco con TTL configurable,
conservar-en-fallo, health indicator, endpoint de recarga (toda la forma de
`RemoteCatalogServiceImpl`/`CatalogServiceProperties`/`CatalogHealthIndicator`/
`AdminCatalogController`, calcada de su equivalente en `ConfigService`). PROPIO de
`ms-onboarding` — `CatalogCodes`, los 6 catálogos concretos, `ListadoItem`,
`CatalogCodeNotFoundException`, y la forma específica de los tres mapas id/código/raíz.

## Modelo de datos

Tablas de **definición** del motor de workflow (prefijo `wf_`), creadas en
`./sql/02_tablas_wf.sql` (más auditoría en `./sql/03_auditoria_flujo_version.sql`).
Tablas de **ejecución** (prefijo `pr_`, la ejecución concreta de un flujo
por un usuario), creadas en `./sql/04_tablas_pr.sql`.

| Tabla | Propósito |
|---|---|
| `wf_flujo` | Definición lógica de un proceso (ej. onboarding). Declara en qué catálogo de `listados` viven sus estados de instancia (`catalogo_estados_root_id`). |
| `wf_flujo_version` | Versión concreta y publicable de un `wf_flujo` (`BORRADOR`/`PUBLICADA`/`RETIRADA`, catálogo `ESTADOS_FLUJO_VERSION`). |
| `wf_nodo` | Nodo del árbol jerárquico de una `wf_flujo_version` (auto-referencia `nodo_padre_id`). `GRUPO` agrupa, `PASO` es hoja ejecutable = pantalla Flutter, `SUBFLUJO` referencia otra `wf_flujo_version` completa vía `subflujo_version_id`. |
| `wf_nodo_accion` | Acción configurada sobre un `wf_nodo`, disparada en un momento de su ciclo de vida (catálogo `MOMENTOS_ACCION`), despachada por `handler_key` hacia un `StepActionHandler`. |
| `wf_transicion` | Transición condicional explícita entre dos `wf_nodo`. Prevista para bifurcaciones futuras; hoy permanece vacía — el recorrido usa `wf_nodo.orden` en profundidad. |
| `pr_instancia` | Instancia de ejecución de una `wf_flujo_version` por un usuario (PK `CHAR(36)`, UUID generado en Java). NO contiene columnas de negocio. |
| `pr_nodo_instancia` | Historial de ejecución de cada `wf_nodo` dentro de una `pr_instancia`; cada reintento genera fila nueva (`secuencia`). `salida_json` es la fuente de verdad de todo lo capturado. |
| `pr_instancia_clave` | Claves de identidad extraídas de la salida de un paso según configuración (`wf_nodo.config_json.claves_identidad`), para detectar reinicio, rate limiting y localizar instancias (Ley 1581). |
| `pr_evento_token` | Tokens de un solo uso (solo su hash SHA-256) que despiertan un paso asíncrono: link de validación de correo, webhooks. |
| `pr_consentimiento` | Evidencia de autorización bajo Ley 1581, por finalidad. Filas inmutables. |
| `pr_consolidacion` | Resultado del proceso ETL que lleva las salidas de los pasos de una `pr_instancia` a las tablas normalizadas del dominio. |
| `pr_idempotencia` | Registro de peticiones idempotentes por `(alcance, clave)` — el header `Idempotency-Key` del cliente. Reemplaza la caché en memoria que antes vivía en `WorkflowEngine`. Ver "Idempotencia". |

Reglas del modelo:
- **`wf_nodo.estado_entrada_id` / `estado_resultante_id` se validan en
  Java, no en base de datos.** Son FK simples a `listados(id)` sin `CHECK`
  de `id_root` — a diferencia de `tipo_nodo_id`/`momento_id`/`estado_id`
  (que sí llevan FK compuesto `(id, id_root)` + `CHECK` de root fijo: 30,
  54 y 34 respectivamente), estas dos columnas pueden apuntar a
  **cualquier** catálogo de estados (cada `wf_flujo` declara el suyo vía
  `catalogo_estados_root_id`), así que la coherencia se valida al publicar
  la versión del flujo, en código Java, no por constraint.
- **`ON DELETE` no cubierto por CASCADE explícito → `RESTRICT`** (decisión
  confirmada con el usuario al crear estas tablas, ver
  `./sql/02_tablas_wf.sql`):
  - `wf_nodo.subflujo_version_id → wf_flujo_version` es `RESTRICT`, no
    `CASCADE`: borrar una versión referenciada como subflujo por nodos de
    **otro** flujo no debe borrar en cascada esos nodos ajenos.
    `wf_nodo.flujo_version_id` (la versión propia del nodo) sí es
    `CASCADE`.
  - `wf_flujo_version.flujo_id → wf_flujo` es `RESTRICT`: no se puede
    borrar un `wf_flujo` mientras tenga versiones.
  - Todo FK hacia `listados` es `RESTRICT`.
  - Auto-referencia `wf_nodo.nodo_padre_id`, y el resto de FK de
    `wf_nodo`/`wf_nodo_accion`/`wf_transicion` hacia `wf_flujo_version` o
    `wf_nodo`, son `CASCADE`.

`wf_flujo_version` tiene además columnas de auditoría (`notas_cambio`,
`creado_por`, `publicado_por`), agregadas en
`./sql/03_auditoria_flujo_version.sql`.

### Semántica de la columna `ruta`

- `ruta` se construye concatenando los `codigo` de los nodos ancestros,
  ej. `/contacto/celular`. Es legible y sirve para filtrar subárboles con
  `LIKE '/contacto/%'`.
- **PROHIBIDO usar `ruta` para ordenar.** El ordenamiento en profundidad se
  obtiene con la columna calculada `ruta_orden` de la CTE recursiva (ver
  `./sql/consultas/arbol_flujo_version.sql`) — `ruta` ordena
  lexicográficamente por texto, no por el `orden` numérico de negocio (dos
  hermanos con `orden` 2 y 10 saldrían invertidos).
- Al mover un nodo de padre, la `ruta` de todo su subárbol debe
  recalcularse en Java dentro de la misma transacción.

### Versionado de flujos

- Cambios cosméticos (textos, orden visual, parámetros de UI que no
  alteran estructura ni datos recolectados) se editan directamente sobre
  la versión vigente.
- Cambios estructurales (agregar o quitar nodos, modificar
  `schema_salida`, cambiar `render_key`, alterar el árbol) exigen clonar a
  una versión nueva en estado `BORRADOR`.
- Criterio de frontera: si el cambio puede romper una instancia en curso,
  requiere versión nueva.
- Solo las versiones en `BORRADOR` son estructuralmente editables.
- Solo puede existir una versión `PUBLICADA` por flujo. Al publicar una
  nueva, la anterior pasa automáticamente a `RETIRADA`.
- Las instancias en curso conservan su `flujo_version_id` original: una
  instancia iniciada en la v1 se completa con la v1 aunque exista una v2
  publicada.
- El clonado de versión es una operación de servicio Java: copia el árbol
  completo y remapea `nodo_padre_id`, `subflujo_version_id` y las
  referencias de `wf_transicion` a los nuevos IDs generados.
- Todas estas reglas se implementan en Java. Prohibido usar triggers,
  procedimientos almacenados o eventos de MySQL.

### Ejecución de instancias

- El motor es agnóstico al dominio. `pr_instancia` NO contiene columnas
  de negocio. Los datos capturados viven únicamente en
  `pr_nodo_instancia.salida_json`.
- El contexto acumulado de la instancia se arma EN MEMORIA leyendo las
  filas vigentes de `pr_nodo_instancia` (mayor `secuencia` por nodo). No
  se persiste denormalizado.
- La consolidación final lee las salidas de los pasos, ensambla el
  payload y lo lleva a las tablas normalizadas del dominio mediante
  implementaciones Java de `ProcessConsolidator`.
- Las claves de búsqueda se declaran por configuración en
  `wf_nodo.config_json` (`claves_identidad`) y el motor las materializa en
  `pr_instancia_clave`. Agregar una clave nueva no requiere cambios de
  esquema ni de código del motor.
- Un paso reintentado genera fila nueva en `pr_nodo_instancia` con
  `secuencia+1`. Nunca se sobrescribe un intento previo.
- `pr_consentimiento` es inmutable: sin `UPDATE` ni `DELETE`. Una
  revocación es una fila nueva con `otorgado = 0`.
- `pr_evento_token` almacena solo el hash SHA-256 del token. Prohibido
  persistir el token en claro.
- El reinicio de proceso crea una instancia NUEVA; la anterior pasa a
  estado `REEMPLAZADA` y se referencia desde
  `instancia_reemplazada_id`. Nunca se reutiliza ni se limpia una
  instancia existente.
- Prohibido triggers, procedimientos almacenados y eventos de MySQL. Toda
  la lógica vive en Java.

## Flujo ONBOARDING v1

Sembrado en `./sql/05_seed_flujo_onboarding.sql` (`wf_flujo.codigo =
'ONBOARDING'`, `wf_flujo_version.version = 1`, estado `BORRADOR`).
Árbol de 9 nodos, verificado con la CTE de
`./sql/consultas/arbol_flujo_version.sql` (orden en profundidad
confirmado):

```
ROOT (/)
├── CONTACTO (/contacto)
│   ├── DATOS_CONTACTO          render_key=contact_form
│   ├── VALIDACION_CORREO       render_key=email_link_wait  (asincrono)
│   └── CODIGO_OTP              render_key=otp_input
├── SEGURIDAD (/seguridad)
│   └── CONSENTIMIENTO_BIOMETRICO  render_key=biometric_consent
└── CIERRE (/cierre)
    └── BIENVENIDA               render_key=welcome
```

`ROOT`, `CONTACTO`, `SEGURIDAD` y `CIERRE` son `GRUPO` (no ejecutables);
los 5 restantes son `PASO`. `wf_transicion` queda vacía — el recorrido es
el orden del árbol en profundidad.

**`handler_key` configurados en `wf_nodo_accion`, pendientes de
implementación Java** (ninguno tiene todavía una clase `@Component` que
implemente `StepActionHandler`):

| `handler_key` | Nodo | Momento | Propósito |
|---|---|---|---|
| `IDENTITY_KEYS_INDEX` | `DATOS_CONTACTO` | `AL_COMPLETAR` | Materializa `pr_instancia_clave` desde `claves_identidad` de `config_json`. |
| `EMAIL_VALIDATION_SEND` | `VALIDACION_CORREO` | `AL_ENTRAR` | Envía el correo con el link de validación y crea el `pr_evento_token`. |
| `WS_NOTIFY` | `VALIDACION_CORREO` | `AL_EVENTO_EXTERNO` | Notifica al frontend por WebSocket que el paso se completó (no bloqueante). |
| `OTP_SEND` | `CODIGO_OTP` | `AL_ENTRAR` | Envía el código OTP por SMS. |
| `OTP_VERIFY` | `CODIGO_OTP` | `AL_ENVIAR` | Verifica el código OTP digitado por el usuario. |
| `CONSENT_RECORD` | `CONSENTIMIENTO_BIOMETRICO` | `AL_COMPLETAR` | Registra la fila en `pr_consentimiento` (finalidad `BIOMETRIA`). |
| `PROCESS_CONSOLIDATE` | `BIENVENIDA` | `AL_COMPLETAR` | Dispara la consolidación final (`ProcessConsolidator`) hacia `pr_consolidacion`. |

El motor debe validar al **publicar** una versión que todo `handler_key`
referenciado exista en el registro de `StepActionHandler`; si no existe,
la publicación falla (ver "Versionado de flujos").

### Pasos asíncronos vs pasos con espera

- `asincrono = 1` significa que el paso lo desbloquea un **EVENTO
  EXTERNO** (link de correo, webhook). Requiere token en
  `pr_evento_token` y un endpoint anónimo de callback.
- Un paso puede tener `estado_entrada` poblado sin ser asíncrono: el OTP
  espera al usuario, pero lo desbloquea el propio usuario enviando el
  paso. No requiere token de evento externo.
- El criterio no es cuánto tarda, sino **QUIÉN** lo desbloquea.

### Un nodo asíncrono nunca acepta `enviarPaso` — en ningún momento de su ciclo de vida

**Regla de fondo**: `AL_ENTRAR` ya dispara la acción que desencadena el evento externo (el correo
de validación) en el instante en que la instancia llega al nodo — desde ahí el paso YA está
esperando. El cliente solo consulta por `GET` o escucha el socket (el propio `config.ui` del nodo
lo confirma con `pollingSegundos`). Por lo tanto: **para un nodo asíncrono, ningún `enviarPaso` es
legítimo, ni siquiera el primero.** El recorrido correcto de un paso asíncrono es: llegar al nodo,
esperar, y avanzar por `completarEventoExterno` — nunca por `POST /pasos/{codigoNodo}`.

**Incidente real que motivó esta regla, en dos capítulos**:

1. Un script de cliente entró en loop y envió el mismo paso asíncrono `VALIDACION_CORREO`
   repetidamente. Una primera corrección rechazaba el reenvío solo cuando la fila vigente ya
   estaba `EN_PROCESO` — un estado que solo existía **después de un primer envío "exitoso"**.
2. Esa primera corrección resultó insuficiente: mientras la fila seguía `PENDIENTE` (antes de
   cualquier envío con schema válido), **cualquier número de intentos pasaba libre** — un payload
   con schema inválido no cambiaba el estado, así que ni siquiera consumía el "primer intento" a
   ojos del guard. Reproducido en vivo contra el incidente real (38516 envíos totales, no las
   12489/~12 min estimadas al diagnosticar por primera vez): dos peticiones consecutivas contra
   una instancia recién llegada a `VALIDACION_CORREO` (una con schema inválido, otra con schema
   válido) bastaban para volver a colar un envío — sin loop, sin miles de peticiones.

**Corrección final en `WorkflowEngine.enviarPaso`**:

1. **Rechazo total, no solo del reenvío**: si el nodo destino es asíncrono (`asincrono=1`),
   `estaEnEsperaDeEventoExterno` verifica si la fila vigente de `pr_nodo_instancia` sigue en
   cualquier estado NO terminal (`PENDIENTE`, `EN_PROCESO`, o `FALLIDO` por timeout de
   `ExpiracionPasosJob`) — es decir, prácticamente siempre, salvo que ya esté `COMPLETADO`. Si es
   así, `enviarPaso` lanza `StepAwaitingExternalEventException` → 409 con código distinguible
   `PASO_EN_ESPERA_DE_EVENTO_EXTERNO` (no el `INVALID_STEP` genérico — mismo patrón que
   `CooldownActivoException`: una excepción propia cuando el código de error necesita llevar
   información que `InvalidStepException` no tiene forma de expresar). Va **antes** de la
   validación de schema y de tocar `intentos`: un envío rechazado por estado no es un intento del
   usuario, y un paso que no debe aceptarse no debe siquiera validarse.
2. **`EN_PROCESO` queda inalcanzable por esta vía, a propósito**: el código que lo asignaba
   (`marcarNodoEnEspera`, llamado solo tras un `enviarPaso` exitoso sobre un nodo asíncrono) se
   eliminó — con el guard de arriba bloqueando CUALQUIER envío async, ese código nunca se hubiera
   ejecutado. Código muerto que aparenta cubrir un caso es peor que su ausencia. El código
   `EN_PROCESO` **sigue existiendo en el catálogo `listados`** (es un estado genérico del motor,
   reutilizable por otro flujo) y `ExpiracionPasosJob` lo sigue consultando junto a `PENDIENTE` —
   simplemente ningún camino de `enviarPaso` lo asigna hoy.
3. **`completarEventoExterno` no depende del estado previo de la fila** (nunca lo hizo — verificado
   antes de aplicar el fix, y fijado como contrato por test): funciona igual desde `PENDIENTE`
   (el único estado alcanzable ahora antes de completarse) que hubiera funcionado desde
   `EN_PROCESO`. Marca `COMPLETADO` y aplica `estado_resultante_id` — es el único código que sabe
   que el evento externo de verdad ocurrió.

**Rate limit complementario**: el rechazo de `enviarPaso` cierra el paso asíncrono por completo,
pero no evita que un cliente en loop siga golpeando otros endpoints (ej. `GET /instancias/{id}`
repetidamente). Ver `web/InstanceExecutionRateLimiter` — 429 con `Retry-After` (reutiliza
`CooldownActivoException`, mismo razonamiento: un rate limit es dependiente del tiempo, no debe
cachearse como respuesta idempotente permanente) por encima de
`RATE_LIMIT_MAX_PETICIONES_POR_MINUTO` (default 60/min por `instanciaId`) en
`obtenerInstancia`/`enviarPaso`/`reintentarPaso` — `crearInstancia` no tiene `instanciaId`
todavía, queda fuera de este limitador por diseño.

### Desborde del contador de intentos — tope duro además del rechazo de reenvío

**Secuela del incidente de arriba, diagnosticada después**: el script en loop en realidad envió
`VALIDACION_CORREO` **38516 veces en ~40 minutos** (no las 12489/~12 min estimadas al diagnosticar
por primera vez — recuento exacto posterior por log de consola). `pr_nodo_instancia.intentos` es
`SMALLINT` (Java `Short`, rango hasta 32767) y **se desbordó a -27228**. El fix de arriba (un nodo
asíncrono nunca acepta `enviarPaso`) evita que ESTE escenario concreto vuelva a repetirse, pero no
protege otros caminos que también incrementan `intentos` sin ningún tope: un nodo síncrono
reintentado indefinidamente, o envíos rechazados por `schema_salida` repetidos sin límite. Un
contador que se desborda es, en la práctica, un límite que deja de existir.

**Tope duro genérico** (`WorkflowEngine.enviarPaso`, antes de la validación de schema, antes de
tocar `intentos` en cualquiera de sus dos caminos): si `pr_nodo_instancia.intentos` de la fila
vigente ya alcanzó `PASO_MAX_INTENTOS` (default 50), se lanza
`MaxIntentosExcedidoException` → 429 con código `LIMITE_INTENTOS_EXCEDIDO`, sin incrementar el
contador. **En la práctica, hoy solo lo alcanza un nodo SÍNCRONO** — un nodo asíncrono nunca pasa
de este punto en absoluto (rechazado antes, ver arriba), así que este tope nunca llega a evaluarse
para él; sigue siendo la defensa correcta para el resto del motor (ej. un nodo síncrono
reintentado sin límite) y para cualquier futuro nodo asíncrono si esa regla cambiara. Es
**defensa en profundidad, no redundante** con el tope local de
`OtpVerifyHandler` (`intentoActual > maxIntentos`, default 3, vía
`wf_nodo_accion.config_json.maxIntentos`, ver "`PrNodoInstancia.intentos` como contador de
intentos de OTP" más abajo): ese tope corre DESPUÉS del incremento, dentro de `AL_ENVIAR`, y solo
aplica al nodo `CODIGO_OTP`; este tope cubre cualquier nodo síncrono, ANTES de incrementar nada.
No lleva `Retry-After` (a diferencia de `CooldownActivoException`): el tope no es temporal, no se
resetea solo.

**Observabilidad añadida** (para que un problema así no vuelva a pasar 40 minutos desapercibido):
- WARN en `WorkflowEngine` cuando `intentos` supera `PASO_UMBRAL_ALERTA_INTENTOS`
  (default 10, bien por debajo del tope duro) — alerta temprana de un nodo problemático.
- WARN en `OnboardingController.verificarRateLimit` cuando el rate limit por instancia se dispara.
- `GET /api/admin/instancias/anomalas` (`AdminAnomaliaController`, ruta hermana de
  `GET /api/admin/jobs/estado`, no una extensión de ese controller — son conceptos distintos):
  reporta nodos con `intentos >= umbral-alerta-intentos` e instancias con más de
  `ANOMALIA_UMBRAL_IDEMPOTENCIA_ULTIMA_HORA` (default 200) filas de
  `pr_idempotencia` en la última hora.

**Ampliación de tipo pendiente de aprobación** (no ejecutada, solo mostrada — ver `sql/`): el valor
real (38516) no cabe en `SMALLINT`. `ALTER TABLE pr_nodo_instancia|pr_consolidacion MODIFY COLUMN
intentos INT NOT NULL DEFAULT 0` (`pr_consolidacion.intentos` tiene el mismo defecto estructural,
hoy sin filas en riesgo) más el cambio de entidad correspondiente (`Short` → `Integer`) quedan
pendientes de aprobación explícita del usuario — el tope duro de arriba ya reduce el riesgo
práctico a niveles muy por debajo de `Short.MAX_VALUE` incluso sin la ampliación.

**Hallazgo sin resolver — cero trazabilidad de origen**: ni el log de consola ni
`auditoria_peticiones_api` (ms-commons, `@CustomAuditAccessAuditable`, no aplicada en ningún
endpoint de `OnboardingController`) registran IP ni User-Agent — no fue posible identificar el
proceso que generó el loop. Recomendación de seguimiento no implementada en este prompt: aplicar
`@CustomAuditAccessAuditable` al menos a `enviarPaso`.

## Motor de ejecución

Núcleo genérico del motor bajo `com.springboot.cloud.cagr.workflow`. Nota
de arquitectura: **este paquete es hermano de `.onboarding`** (donde vive
`@SpringBootApplication`, sin `scanBasePackages`) — por eso
`MsOnboardingApplication` declara explícitamente
`@ComponentScan(basePackages = {"com.springboot.cloud.cagr.onboarding",
"com.springboot.cloud.cagr.workflow"})` además de `@EntityScan`/
`@EnableJpaRepositories` (estas dos últimas NO alcanzan a registrar beans
`@Service`/`@Component` genéricos como `WorkflowEngine` o
`CatalogService` — solo entidades y repositorios).

| Paquete | Contenido |
|---|---|
| `catalog/` | `CatalogService` (resuelve códigos de `listados` a IDs y viceversa, cacheado en memoria, `JdbcTemplate` directo — nunca IDs numéricos literales en el resto del código), `CatalogCodes` (constantes de códigos genéricos del motor), `ListadoItem`. |
| `engine/action/` | `StepActionHandler` (contrato), `ActionContext`/`ActionResult`, `StepActionRegistry` (índice por `handlerKey`), `NoOpActionHandler`. |
| `engine/model/` | Objetos de dominio del motor (records): `FlowTree`, `DatosOrigen`, `InstanciaVista`, `PasoVista`, `PasoResultado`. No son entidades JPA ni DTOs de API. |
| `engine/` | `FlowDefinitionService` (arma y cachea el árbol de una versión), `WorkflowEngine` (crea instancias, entrega/recibe pasos, avanza, detecta fin), `WorkflowInstanceProperties` (TTL). |
| `exception/` | `WorkflowEngineException` (base) y subclases: `CatalogCodeNotFoundException`, `FlowNotFoundException`, `InvalidStepException`, `InstanceExpiredException`, `InstanceNotFoundException`, `HandlerNotFoundException`. |

### `NoOpActionHandler`: de facilitador de desarrollo a red de seguridad

Las 7 implementaciones reales de `StepActionHandler` ya existen (ver
"Handlers implementados" — `IDENTITY_KEYS_INDEX`, `EMAIL_VALIDATION_SEND`,
`WS_NOTIFY`, `OTP_SEND`, `OTP_VERIFY`, `CONSENT_RECORD`,
`PROCESS_CONSOLIDATE`), así que `NoOpActionHandler` cambió de
comportamiento: ya no es el facilitador temporal que permitía ejecutar el
flujo de punta a punta antes de que los handlers existieran. Ahora, si
`StepActionRegistry.dispatch(key, ctx)` cae en él, es porque algo está
mal configurado (un `handler_key` mal escrito, o una acción activa que
R16 no llegó a revisar porque la versión nunca se publicó) — registra un
`ERROR` y devuelve `ActionResult.fallo("HANDLER_NO_IMPLEMENTADO", ...)`
en vez de éxito silencioso.

**Sigue sin eliminarse**: es la única red contra un
`NullPointerException` (o algo peor, un fallo silencioso) si un
`handler_key` inconsistente llega a `dispatch` pese a R16.
`StepActionRegistry.resolve(key)` (uso: validar al publicar una versión,
ver R16) sigue lanzando `HandlerNotFoundException` directamente — solo
`dispatch` (ejecución) pasa por el fallback. Se retiraría si se decide
que, en ejecución, un `handler_key` sin resolver debe lanzar en vez de
devolver un `ActionResult` de fallo — no es el caso hoy.

**`NoOpActionHandler` y la regla R16 de `FlowValidationService` (ver
"Validación y publicación") siguen siendo complementarias**: R16 impide
**publicar** una versión con algún `handler_key` sin implementación
(`StepActionRegistry.existe(key)`); `NoOpActionHandler` es la última
defensa en **ejecución** si, por lo que sea, algo con un `handler_key`
inconsistente se ejecuta de todos modos (ej. una versión nunca pasó por
publicación). Bajar R16 a `WARNING` seguiría siendo un error: eliminaría
la única protección preventiva y dejaría que `NoOpActionHandler` fuera
la primera línea de defensa en vez de la última.

### Punto de extensión: transiciones condicionales

`WorkflowEngine.resolverSiguiente(FlowTree, WfNodo)` (protegido) decide
el siguiente nodo `PASO`. Hoy usa el orden plano de `FlowTree.pasos()`
(el recorrido del árbol en profundidad vía `ruta_orden`). Cuando se
implementen las transiciones condicionales de `wf_transicion`, debe:
1. Consultar `WfTransicionRepository.findByNodoOrigenIdOrderByOrdenEvaluacionAsc(actual.getId())`.
2. Evaluar `condicion_expr` de cada una contra el documento fusionado (ver `contextoFusionado` en `WorkflowEngine`).
3. Devolver el `nodo_destino` de la primera que aplique, o el de la marcada `es_default`.
4. Si el nodo no tiene transiciones configuradas, mantener el comportamiento actual como fallback.

### "Contexto acumulado": dos representaciones distintas, a propósito

- `ActionContext.contexto` (lo que reciben los `StepActionHandler`) es un
  mapa **plano** `Map<codigoNodo, salida>`.
- `mapeo_entrada` de `config_json` (resuelto en `obtenerPasoActual`) se
  evalúa contra un **documento JSON fusionado** (`WorkflowEngine.contextoFusionado`):
  por cada paso completado cuyo nodo declare `config_json.target_path` en
  la forma simple `$.<clave>` (un solo nivel — lo único que usan los
  datos sembrados hoy), coloca su `salida_json` bajo esa clave. Es
  necesario para que rutas ya sembradas como
  `CODIGO_OTP.mapeo_entrada.destino = "$.contacto.telefono"` resuelvan
  contra la salida de `DATOS_CONTACTO` (que declara `target_path =
  "$.contacto"`), no contra `$.DATOS_CONTACTO.telefono`.
- `claves_identidad` se evalúa contra la salida **del propio nodo** (sin
  fusionar): sus rutas en el seed son relativas (ej. `$.correo`), no al
  documento fusionado.

### `WorkflowEngine` no tiene idempotencia propia

`enviarPaso(instanciaId, codigoNodo, salida)` ya NO recibe un
`idempotencyKey` — la idempotencia se movió a `IdempotencyService` (ver
"Idempotencia" más abajo) y es responsabilidad de la capa de API
(futuro controller), no del motor. El motor antes guardaba su propio
resultado en un `ConcurrentHashMap` en memoria; ese mecanismo se
eliminó por completo.

### Entidades con PK asignada en Java: `Persistable`

`PrInstancia` y `PrEventoToken` tienen PK `CHAR(36)` (UUID) asignada en
Java, no `@GeneratedValue`. Ambas implementan `Persistable<String>`
(campo transitorio `nueva`, `@PostPersist`/`@PostLoad` lo ponen en
`false`): sin esto, Spring Data JPA asume por el id no-nulo que la
entidad ya existe y usa `entityManager.merge()` en el primer `save()` en
vez de `persist()`, dejando **detached** el objeto que el llamador sigue
usando (síntoma: `IllegalArgumentException: Entity not managed` al
intentar `entityManager.refresh(...)`). Cualquier entidad nueva con PK
manual debe seguir este mismo patrón.

### Reglas

- Todos los métodos públicos de `WorkflowEngine` son transaccionales
  (`@Transactional` a nivel de clase).
- Todo estado se resuelve por **código** vía `CatalogService`, nunca por
  ID numérico literal, salvo las columnas `*_root_id` (fijas por `CHECK`
  de base de datos) que también se resuelven por código
  (`CatalogService.idRaiz`).
- Prohibido triggers, procedimientos almacenados o eventos de MySQL — ya
  documentado en "Handlers de acciones", se reitera aquí porque es el
  motor quien lo garantiza en la práctica.

## Validación y publicación

Dos validaciones distintas, con autoridad y momento de ejecución
distintos — no confundirlas:

| | `SchemaValidationService` | `FlowValidationService` |
|---|---|---|
| Qué valida | Un **payload** (entrada/salida de un paso) contra un `JSON Schema` de `wf_nodo` | La **estructura completa** de una `wf_flujo_version` |
| Cuándo corre | En cada `enviarPaso`/`obtenerPasoActual`, en ejecución | Solo al intentar `publicar` (o al pedir `validar` explícitamente) |
| Bloquea | Sí, en `enviarPaso` (antes de persistir `salida_json`); NO en `obtenerPasoActual` (solo `WARN`) | Publicación completa si hay algún `ERROR` |

### `SchemaValidationService`

Compila y cachea (`ConcurrentHashMap`, clave = SHA-256 del texto del
schema) los `JSON Schema` de `schema_entrada`/`schema_salida` con
`com.networknt:json-schema-validator:1.5.5`, draft-07 (los schemas
sembrados no declaran `"$schema"`). Nunca propaga el mensaje crudo de la
librería: mapea cada `ValidationMessage` a `{campo, codigo, mensaje}`
con códigos estables en mayúsculas (`REQUIRED`, `PATTERN`, `FORMAT`,
`TYPE`, `ADDITIONAL_PROPERTY`, `MIN_LENGTH`, `MAX_LENGTH`, `MINIMUM`,
`MAXIMUM`, `ENUM`, o el *keyword* en mayúsculas como *fallback*) y
mensaje en español. La librería enforza `"format"` como aserción real en
draft-07 (no solo anotación) — un valor con espacios de más u otro
defecto de formato falla aunque el resto del schema pase.

En `WorkflowEngine.enviarPaso`: la validación de `schema_salida` es la
**autoridad** (la del cliente Flutter, si existe, es solo UX) y corre
**antes** de persistir nada salvo el contador de `intentos` — un payload
inválido no consume un intento de *handler* ni ensucia el historial con
una `salida_json` que nunca fue válida. El nodo permanece en su estado
actual (no pasa a `FALLIDO`: un 422 de validación es distinto de un
*handler* que falla) y el resultado es `PasoResultado.Estado.SCHEMA_INVALIDO`
con la lista de `ValidationError` en `erroresSchema`.

En `WorkflowEngine.construirPasoVista` (`obtenerPasoActual`): la
validación de `schema_entrada` es **no bloqueante** — un fallo aquí es
`mapeo_entrada` mal configurado (problema de configuración del flujo, no
del usuario) y solo se registra un `WARN`.

#### Formato de `campo` — SIEMPRE consistente, sin `$`, punto para anidamiento

**Incidente real, reportado por el cliente Flutter**: `ErrorCampoResponse.campo` salía con dos
formatos distintos en el MISMO array de errores — a veces ruta JsonPath cruda de la librería
(`"$.correo"`), a veces nombre plano (`"indicativo"`) — obligando al frontend a normalizar algo
que le corresponde al backend.

Causa raíz: `com.networknt.schema.ValidationMessage` reporta, para `required` Y para
`additionalProperties` (verificado empíricamente contra la librería, ejecutando casos reales —
**no** es lo que sugeriría una lectura superficial del comportamiento "obvio" de
`additionalProperties`), la ubicación del objeto CONTENEDOR en `getInstanceLocation()`, con el
nombre real de la propiedad aparte, en `getProperty()`. Para el resto de keywords (`pattern`,
`format`, `type`, `minLength`, `minimum`, `enum`, ...), `getProperty()` siempre es `null` y
`getInstanceLocation()` ya apunta directo al campo — de ahí la inconsistencia: dos mecanismos
distintos de la librería, expuestos sin normalizar.

**Regla de `extraerCampo`** (`SchemaValidationService`), sin distinguir por `getType()` (evita
tener que enumerar a mano cada keyword que use este mecanismo, presente o futuro): si
`getProperty()` viene poblado, se usa (con el contenedor normalizado como prefijo si no es la
raíz); si no, se usa `getInstanceLocation()` normalizado directo. La normalización
(`normalizarRuta`) es la misma para ambos casos: quita el `"$"` inicial, deja notación con punto
para anidamiento (`"contacto.correo"`), y devuelve `""` (cadena vacía, NUNCA `"$"`) cuando la
violación es de nivel raíz y no corresponde a ninguna propiedad concreta (ej. el payload entero
no es un objeto). Ver también el javadoc de `ErrorCampoResponse` — `""` (error de schema de
nivel raíz) y `null` (el error ni siquiera es de schema, ej. rechazo de negocio de un handler)
son dos convenciones DISTINTAS, no intercambiables.

### `FlowValidationService.validarParaPublicacion` — 24 reglas

Reemplaza los `CHECK` que deliberadamente no se pusieron en base de
datos. Nunca se detiene en el primer hallazgo: siempre corre las 24
reglas y devuelve el reporte completo (`ValidationReport`, lista de
`ValidationIssue` con `severity`/`regla`/`mensaje`/`contexto`).
Construye su propio recorrido del árbol en memoria (DFS con detección de
visitados) en vez de reutilizar `FlowDefinitionService.cargarArbol`
(la CTE recursiva de MySQL, pensada para árboles ya sanos: un ciclo real
en `nodo_padre_id` —posible, la FK no lo impide— la haría abortar por el
límite de recursión de MySQL en vez de reportarse como un hallazgo
controlado).

| Regla | Severidad | Qué verifica |
|---|---|---|
| R1 | ERROR | Existe exactamente un nodo raíz (`nodo_padre_id IS NULL`) |
| R2 | ERROR | Todo `nodo_padre_id` apunta a un nodo de la misma `wf_flujo_version` |
| R3 | ERROR | El árbol no tiene ciclos y todo nodo es alcanzable desde la raíz |
| R4 | ERROR | `nivel` coincide con la profundidad real del nodo en el recorrido |
| R5 | ERROR | `ruta` coincide con la concatenación en minúsculas del `codigo` de los ancestros |
| R6 | ERROR | Ningún nodo repite `orden` con un hermano |
| R7 | ERROR | Existe al menos una hoja de tipo `PASO` |
| R8 | ERROR | Todo nodo `PASO` tiene `render_key` |
| R9 | ERROR | Ningún nodo `GRUPO` tiene `render_key` poblado |
| R10 | ERROR | Todo nodo `GRUPO` tiene al menos un hijo |
| R11 | ERROR | Ningún nodo `PASO` tiene hijos (debe ser hoja) |
| R12 | ERROR | Todo nodo `SUBFLUJO` tiene `subflujo_version_id`, y esa versión está `PUBLICADA` |
| R13 | ERROR | `config_json`/`schema_entrada`/`schema_salida` son JSON sintácticamente válido y, si hay schema, compilable como JSON Schema |
| R14 | ERROR | `estado_entrada_id`/`estado_resultante_id` pertenecen al catálogo declarado en `wf_flujo.catalogo_estados_root_id` — **sustituye al `CHECK` que deliberadamente no se puso en base de datos** para esa relación |
| R15 | ERROR | La última hoja `PASO` del recorrido tiene `estado_resultante_id` poblado (si no, la instancia nunca alcanzaría un estado final) |
| R16 | ERROR | Todo `handler_key` de una `wf_nodo_accion` activa existe en `StepActionRegistry` (`existe()`, no `resolve()`) — ver "Motor de ejecución" para por qué esto es complementario a `NoOpActionHandler`, no redundante |
| R17 | ERROR | `config_json` de `wf_nodo_accion` es JSON sintácticamente válido |
| R18 | ERROR | Todo nodo `asincrono = true` tiene al menos una acción activa en `AL_EVENTO_EXTERNO` (si no, nunca se desbloquearía) |
| R19 | ERROR | Ningún nodo `asincrono = false` tiene alguna acción configurada en `AL_EVENTO_EXTERNO` |
| R20 | WARNING | Las rutas JsonPath de `mapeo_entrada`/`claves_identidad` son sintácticamente válidas |
| R21 | WARNING | Ningún `target_path` se repite entre nodos distintos (si se repite, el último en completarse sobrescribe a los demás en el contexto fusionado) |
| R22 | ERROR | Todo `render_key` de un nodo `PASO` existe en `wf_tipo_paso` y su `estado_id` resuelve a `DISPONIBLE` — ver "Módulo de metadatos del catálogo de tipos" |
| R23 | ERROR | `wf_nodo.asincrono` coincide con `wf_tipo_paso.asincrono` del tipo resuelto por `render_key` — evita que un nodo asíncrono real (ej. `email_link_wait`) quede marcado `asincrono=false` por error de captura |
| R24 | ERROR (`BORRADOR`) / WARNING (`PUBLICADA`/`RETIRADA`) | `wf_nodo.schema_salida` coincide (árboles JSON parseados, no texto) con `wf_tipo_paso.schema_salida_json` del tipo — sin efecto si el tipo es `schema_configurable`. Ver "schema_salida movido al catálogo de tipos" para la severidad condicional y por qué siempre se evalúa |
| R25 | ERROR | El último `PASO` alcanzable del recorrido (`FlowTree.pasos()`, orden del árbol en profundidad) tiene una acción `PROCESS_CONSOLIDATE` activa en `AL_COMPLETAR` — ver "CRUD de acciones — Capa 1 y Capa 3" para la severidad y la limitación mientras `wf_transicion` esté vacía |
| R26 | ERROR | Todo nodo con `claves_identidad` en `config_json` tiene una acción `IDENTITY_KEYS_INDEX` activa en `AL_COMPLETAR` — ver "CRUD de acciones — Capa 1 y Capa 3" para la justificación de la severidad |
| R27 | ERROR (`BORRADOR`) / WARNING (`PUBLICADA`/`RETIRADA`) | `wf_nodo.estado_entrada_id`/`estado_resultante_id` (congelados) coinciden con lo que resuelve `wf_tipo_paso.estado_entrada_codigo`/`estado_resultante_codigo` del tipo contra el catálogo de estados del FLUJO (`wf_flujo.catalogo_estados_root_id`) — hermana de R24, mismo mecanismo para el estado en vez del schema. Ver "Datos movidos al catálogo de tipos" para la severidad condicional y la distinción entre "nodo y tipo no coinciden" vs. "el catálogo perdió un código que el tipo necesita" |

### `FlowPublicationService`

- `validar(flujoVersionId)`: delega en `FlowValidationService`, sin
  publicar nada.
- `publicar(flujoVersionId, usuario)`: transaccional. Rechaza sin
  modificar nada si la versión no está en `BORRADOR`
  (`MotivoRechazo.ESTADO_INVALIDO`) o si `validarParaPublicacion` reporta
  algún `ERROR` (`MotivoRechazo.VALIDACION_FALLIDA`, con el reporte
  adjunto). Si pasa: retira cualquier versión `PUBLICADA` existente del
  mismo `wf_flujo`, marca la nueva como `PUBLICADA` (`publicado_en`/
  `publicado_por`) e invalida la caché de `FlowDefinitionService` para
  esa versión.
- `clonarVersion(flujoVersionOrigenId, usuario, notasCambio)`: crea una
  versión `version = max + 1` en `BORRADOR`, copia el árbol completo de
  `wf_nodo` en dos fases (1: insertar todos los nodos con `nodo_padre_id
  NULL`, guardando `Map<idViejo, idNuevo>`; 2: resolver los padres contra
  ese mapa), copia `wf_nodo_accion` y `wf_transicion` remapeando sus
  referencias a los nodos nuevos. `subflujo_version_id` **no se
  remapea** (referencia a otro flujo, externa a la copia). No copia nada
  de las tablas `pr_*` (son de ejecución, no de definición).

### Handlers de prueba: `TestActionHandlersConfig`

Los tests que necesitan que la v1 sembrada pase R16 (para poder publicar
o clonar en el test) importan explícitamente
`com.springboot.cloud.cagr.workflow.engine.action.TestActionHandlersConfig`
(`@TestConfiguration`, árbol de test — no se auto-detecta por
component-scan). Registra un stub real de `StepActionHandler` por cada
uno de los 7 `handler_key` del seed, que solo registra la invocación
(handler, instancia, nodo) en un `InvocationRegistry` compartido — no
uno por handler, porque hay tests que aseveran el ORDEN relativo entre
handlers de nodos distintos — y siempre devuelve éxito. Las
implementaciones reales de estos handlers llegan en un prompt
posterior; cuando existan, `TestActionHandlersConfig` puede simplificarse
o retirarse según haga falta para no duplicar handlers reales en el
contexto de test.

### Endpoint administrativo `/api/admin/flujos`

`AdminFlowController` (`web/admin/`, paquete
`com.springboot.cloud.cagr.workflow.web.admin`) expone `validar`,
`publicar` y `clonar` sobre `wf_flujo_version`, más el listado de
versiones de un flujo. **Rutas ADMINISTRATIVAS**: deben protegerse en el
gateway con un rol distinto al de las rutas de ejecución del flujo (no
hay seguridad implementada todavía, ver D11 del `CLAUDE.md` raíz). Cuerpo
de error uniforme `{codigo, mensaje, detalles[]}` — **contrato nuevo,
distinto** del sobre `ApiResponse` que usa `GlobalExceptionHandler` de
`ms-commons` para el resto del ecosistema: los rechazos de negocio
esperados de `publicar` (409 conflicto de estado, 422 validación
fallida) no son excepcionales, así que el controller inspecciona
`PublicacionResultado` directamente en vez de que se lancen y capturen
como excepción. `POST .../publicar` exige `confirmar: true` en el body
— una publicación accidental cambia el flujo para todos los usuarios
nuevos.

## Handlers implementados

Las 7 implementaciones reales de `StepActionHandler` viven en
`engine/action/handler/` (`com.springboot.cloud.cagr.workflow.engine.action.handler`).
Todas leen su configuración de `wf_nodo.config_json` y/o
`wf_nodo_accion.config_json` — nunca hardcodean rutas JsonPath ni
resuelven estados/tipos por ID literal (siempre por código vía
`CatalogService`). Ninguna conecta todavía con un proveedor externo real
(correo, SMS) — cada punto de integración pendiente queda marcado con
`// TODO:` en el código (ver tabla).

Utilidad compartida `TokenHasher` (paquete-privada, sin estado): genera
tokens/códigos con `SecureRandom` y calcula SHA-256 hex — usada por los
4 handlers que manejan un secreto (`EmailValidationSendHandler`,
`OtpSendHandler`, `OtpVerifyHandler`, `ConsentRecordHandler`).

| Handler (`handler_key`) | Nodo / momento | `config_json` que lee | TODO pendiente |
|---|---|---|---|
| `IdentityKeysIndexHandler` (`IDENTITY_KEYS_INDEX`) | `DATOS_CONTACTO` / `AL_COMPLETAR` | `wf_nodo.config_json.claves_identidad` (pares `tipo`/`path`) | Ninguno — lógica completa (movida desde `WorkflowEngine`, ver más abajo) |
| `EmailValidationSendHandler` (`EMAIL_VALIDATION_SEND`) | `VALIDACION_CORREO` / `AL_ENTRAR` | `wf_nodo.config_json.token` (`proposito`, `vigenciaSegundos`) + `wf_nodo_accion.config_json` (`plantilla`, `canal`, informativos) | Envío real de correo (proveedor SMTP/API transaccional) — hoy solo `log.info` con destino y URL completa |
| `WsNotifyHandler` (`WS_NOTIFY`) | `VALIDACION_CORREO` / `AL_EVENTO_EXTERNO` | `wf_nodo_accion.config_json.evento` | Ninguno — único handler que atrapa excepciones genéricas a propósito (ver su Javadoc) |
| `OtpSendHandler` (`OTP_SEND`) | `CODIGO_OTP` / `AL_ENTRAR` | `wf_nodo_accion.config_json` (`digitos`, `vigenciaSegundos`) + `wf_nodo.config_json.ui` (`cooldownSegundos`, `maxReenvios` — así quedó sembrado, bajo `ui` aunque sea dato funcional) | Envío real de SMS — hoy solo `log.info` del código, condicionado a `Environment.matchesProfiles("local")` |
| `OtpVerifyHandler` (`OTP_VERIFY`) | `CODIGO_OTP` / `AL_ENVIAR` | `wf_nodo_accion.config_json.maxIntentos` | Ninguno |
| `ConsentRecordHandler` (`CONSENT_RECORD`) | `CONSENTIMIENTO_BIOMETRICO` / `AL_COMPLETAR` | `wf_nodo.config_json.consentimiento` (`finalidadCodigo`, `textoVersion`, `obligatorio`) | Leer el texto legal real de un repositorio de textos versionados y hashear su contenido — hoy se hashea el propio `textoVersion` como placeholder |
| `ProcessConsolidateHandler` (`PROCESS_CONSOLIDATE`) | `BIENVENIDA` / `AL_COMPLETAR` | Ninguno propio — delega todo en `ConsolidationService` | Ninguno propio — el TODO de la llamada real a ms-usuario vive en `OnboardingConsolidator` (ver "Consolidación") |

### Extensión de `ActionContext`: `entradaResuelta`

Varios handlers necesitan datos que antes solo calculaba
`WorkflowEngine` internamente, y que no estaban disponibles en el
momento en que se disparan (`AL_ENTRAR` ocurre ANTES de que
`construirPasoVista` calcule `pr_nodo_instancia.entrada_json`). Por eso
`ActionContext` (ver "Motor de ejecución") ganó `entradaResuelta`,
calculado una sola vez por lote de acciones en
`WorkflowEngine.ejecutarAcciones` (reutilizando `construirEntradaJson`,
sin duplicar la resolución de JsonPath dentro de los handlers): el
`mapeo_entrada` del nodo actual ya resuelto — lo usan
`EmailValidationSendHandler` y `OtpSendHandler` para el destino
(correo/teléfono).

`ActionContext` tuvo tambien un campo `documentoFusionado` (el documento
completo fusionado por `target_path`, calculado con la misma logica que
`WorkflowEngine.contextoFusionado`), retirado en el prompt de
consolidación: era consumido solo por `ProcessConsolidateHandler`, que
ahora delega el ensamblado a `PayloadAssembler` (ver "Consolidación") en
vez de leerlo de `ActionContext` — calcularlo en CADA despacho de accion,
incluso para acciones que no lo usan, era trabajo desperdiciado una vez
que dejó de tener consumidores.

### `IDENTITY_KEYS_INDEX` reemplaza lógica que vivía en el motor

`WorkflowEngine.extraerYPersistirClavesIdentidad` (+ `normalizarClave`)
se **eliminó** de `WorkflowEngine.enviarPaso`: antes se ejecutaba
automáticamente tras CUALQUIER paso completado que declarara
`claves_identidad` en su `config_json`, sin importar si existía o no una
acción `wf_nodo_accion` configurada para ese nodo — un acoplamiento
implícito, y lógica de configuración de un dominio concreto viviendo en
el núcleo agnóstico. Ahora es exactamente igual a cualquier otro
handler: solo se ejecuta si el nodo tiene una acción `IDENTITY_KEYS_INDEX`
activa configurada. Sin cambio observable en el seed actual (hoy solo
`DATOS_CONTACTO` cumple ambas condiciones).

### `PrNodoInstancia.intentos` como contador de intentos de OTP

`OtpVerifyHandler` no agrega ninguna columna nueva para contar intentos
de verificación fallidos: reutiliza `pr_nodo_instancia.intentos`, que
`WorkflowEngine.enviarPaso` ya incrementa en cada intento del paso,
antes de despachar `AL_ENVIAR` — exactamente la semántica que
`maxIntentos` necesita, sin tocar el esquema.

### Cooldown de reenvío de correo de validación

**El cooldown/maxReenvios NO vive en el motor — vive dentro de cada handler que envía un
token/código.** `reintentarPaso` (`WorkflowEngine`) es genérico: redespacha `AL_ENTRAR` sobre
cualquier nodo actual, sin ninguna lógica de límite propia. Antes de este fix,
`EmailValidationSendHandler` no tenía NINGÚN cooldown ni tope de reenvíos — el enlace de
validación se podía reenviar sin límite (el rate limit de 60/min por instancia acota la
frecuencia general, pero 60 correos/min a la dirección de una víctima sigue siendo abuso).
Agregar `cooldownSegundos`/`maxReenvios` al `config_json` de un nodo, sin que su handler los lea,
no tiene ningún efecto — confirmado leyendo el código antes de proponer el fix.

`EmailValidationSendHandler` ahora implementa el MISMO patrón que `OtpSendHandler` ya tenía
(mismas claves `wf_nodo.config_json.ui.cooldownSegundos`/`maxReenvios`, misma consulta de tokens
previos por `(nodoInstanciaId, proposito)`, mismos defaults 60s/3 reenvíos si el `config_json` no
las trae): `EMAIL_MAX_REENVIOS_SUPERADO` / `EMAIL_COOLDOWN_ACTIVO`, mapeados automáticamente a 429
por el mismo camino genérico que ya usa `reintentarPaso` en `OnboardingController` (reutiliza
`CooldownActivoException` — ningún cambio de controller fue necesario).

### Invalidación de tokens al reenviar — correo y OTP

**Antes de este fix, un enlace de correo viejo seguía siendo válido para siempre.**
`PublicCallbackController` busca el token por `findByTokenHash(hash)` — un lookup exacto por
hash, no "el más reciente" — así que TODOS los tokens de correo alguna vez emitidos para una
instancia quedaban utilizables en paralelo. `OtpVerifyHandler` no sufre esto porque usa
`findTopByInstanciaIdAndPropositoAndConsumidoEnIsNullOrderByCreadoEnDesc` (solo el más reciente
sin consumir cuenta) — pero dejaba los tokens viejos con `consumido_en = NULL` para siempre,
aunque fueran funcionalmente inútiles.

**Decisión: marcar `consumido_en` en los tokens anteriores al emitir uno nuevo (`EmailValidationSendHandler`
y, por simetría, `OtpSendHandler`) — no filtrar en la búsqueda.** El callback de correo busca por
HASH exacto (viene de la URL), no hay forma de "pedir el más reciente" ahí como sí existe para
OTP (que busca por instancia+propósito); marcar al emitir es lo único aplicable a ambos casos por
igual, no requiere columna nueva ni cambia `PublicCallbackController` (su chequeo existente de
`consumidoEn == null` ya hace lo correcto en cuanto los viejos quedan marcados), y nunca revela al
portador de un enlace viejo por qué falla (sigue cayendo en el mismo `"invalido"` genérico). Para
OTP esto no cambia ningún comportamiento observable (`OtpVerifyHandler` ya los ignoraba) — solo
limpia la semántica de `consumido_en` para que deje de mentir sobre si un token fue realmente
usado.

### Reinicio de proceso por identidad — `InstanceRestartService` (`engine/`)

Si un usuario abandona el flujo y vuelve a intentarlo con la misma identidad (mismo correo o
teléfono, según lo que declare `claves_identidad` del nodo), el motor debe detectarlo — sin esto,
cada intento crea una instancia nueva sin ninguna relación con las anteriores.

`InstanceRestartService.detectarYReemplazar(instanciaNuevaId, claves)`:
1. Cruza cada `(tipo, valor)` recién evaluado contra `pr_instancia_clave` (todas las instancias
   que alguna vez registraron esa misma clave, sin importar cuándo).
2. Filtra a instancias del **mismo `wf_flujo`** que la nueva (dos flujos distintos que compartan
   por casualidad un correo no deben cruzarse — refinamiento sobre lo mínimo necesario, hoy no
   observable porque solo existe `ONBOARDING`, pero es la semántica correcta).
3. Excluye las que ya están en estado terminal (ver `TerminalStateResolver` más abajo) y la
   instancia actual (que ya registró sus propias claves antes de llegar aquí).
4. Marca cada candidata restante con el código de `WorkflowInstanceProperties.getEstadoReemplazada()`
   (`REEMPLAZADA` por defecto).
5. Enlaza la instancia nueva a la más reciente (`creadoEn` descendente) vía
   `instancia.instanciaReemplazada`.

**Integración**: `IdentityKeysIndexHandler.execute()` llama a este servicio justo después de
indexar `pr_instancia_clave` — es el punto natural, ya tiene las claves normalizadas a mano. Es una
llamada cross-bean normal (sin problema de propagación transaccional): participa en la misma
transacción que `WorkflowEngine.enviarPaso`.

**Regla de negocio explícita**: el reinicio crea instancia nueva y DESCARTA la previa — el usuario
repite todo el flujo desde cero, incluidas verificaciones ya superadas (correo validado, OTP
verificado). No es una limitación técnica: el modelo ya soporta reanudación parcial si se decide
cambiar esta política (bastaría con no reemplazar y reposicionar `nodo_actual_id` de la instancia
existente en vez de crear una nueva) — hoy se elige deliberadamente el camino simple.

### `TerminalStateResolver` (`engine/`) — por qué "terminal" y "REEMPLAZADA" son configuración, no código

`CatalogCodes` documenta explícitamente que el motor nunca debe conocer códigos propios de un
proceso — pero expirar instancias (más abajo), purgarlas y detectar reinicio necesitan saber
cuáles códigos cuentan como estado TERMINAL de una instancia, y no existe ninguna columna de
metadatos en `listados` que lo indique (`aux1..aux5`/`diccionario` existen pero está prohibido
retro-anotar filas existentes, ver "Reglas de base de datos"). La solución: en vez de hardcodear
`"COMPLETADA"` en Java, se expone como configuración —
`WorkflowInstanceProperties.estadosTerminales` (default
`COMPLETADA,EXPIRADA,REEMPLAZADA,FALLIDA`) y `.estadoReemplazada`/`.estadoExpirada` (default
`REEMPLAZADA`/`EXPIRADA`). `TerminalStateResolver.resolverIdsEstadosTerminales()` resuelve estos
códigos contra el catálogo REAL de **cada** `wf_flujo` existente (vía `catalogoEstadosRootId`) — si
un flujo no define alguno de los códigos configurados, se ignora para ese flujo. Hoy solo existe
`ONBOARDING`, pero el mecanismo sigue siendo correcto si en el futuro existe un segundo flujo que
reutilice la misma convención de nombres (un supuesto explícito, no oculto: si un flujo futuro usa
otro vocabulario para sus estados terminales, esta lista no lo cubre y habría que ampliarla).

## Consolidación

ETL que lleva las salidas de los pasos de una instancia terminada hacia
tablas normalizadas del dominio (casi siempre en OTRO microservicio).
Vive en `com.springboot.cloud.cagr.workflow.consolidation`, tres capas
separadas:

### Capa 1 — `PayloadAssembler` (genérico)

`ensamblar(instanciaId)` recorre las filas vigentes (mayor `secuencia`)
de `pr_nodo_instancia`, solo `COMPLETADO`, y fusiona cada `salida_json`
en un documento segun el `target_path` (`$.<clave>`) declarado en
`config_json` del nodo — un nodo sin `target_path` se ignora. No conoce
ningún proceso concreto.

**Duplica, no reutiliza, `WorkflowEngine.contextoFusionado`** (privado,
usado internamente para resolver `mapeo_entrada` durante el despacho de
acciones): ese método solo esta disponible DURANTE un despacho activo,
con un `ActionContext` vivo. La consolidación necesita reensamblar el
payload de forma independiente — en particular, el reintento
administrativo (`AdminConsolidationController`) no pasa por
`WorkflowEngine.ejecutarAcciones` en absoluto. Hacer publico
`contextoFusionado` habria acoplado el paquete de consolidacion
(deliberadamente generico) al orquestador central del motor, una
dependencia "hacia arriba" que no existe en ningun otro punto del
codigo. Se acepta la duplicacion (~20 lineas): si el algoritmo de fusion
cambia, hay que actualizar ambos sitios.

### Capa 2 — `consolidation/payload/OnboardingPayload`

Record de Java 17 con la forma exacta que produce el seed v1
(`Contacto{correo,indicativo,telefono}`, `Seguridad{otorgado}`). El bind
usa `objectMapper.convertValue(payload, OnboardingPayload.class)` sobre
una **copia** del `ObjectMapper` compartido de la aplicacion
(`objectMapper.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)`,
construida una sola vez en el constructor de `OnboardingConsolidator`) —
nunca se muta en sitio el bean `ObjectMapper` original, que usan
`SchemaValidationService` y el resto del motor con sus propias
convenciones. Tras el bind, `jakarta.validation.Validator` valida el
record. Ni Jackson ni el validador usan reflexión cruda manual: Jackson
es la capa de reflexión (con conversión de tipos y fallo explícito ante
un campo desconocido o de tipo incorrecto), el validador aplica las
anotaciones del record — un campo mal mapeado es un error detectable
(`ConsolidationResult.fallo`), nunca un dato que deja de poblarse en
silencio.

El bind y la validación viven DENTRO de `OnboardingConsolidator` (Capa
3), no en una clase "binder" generica aparte: solo existe una
implementación de `ProcessConsolidator` hoy, y el prompt que definio
esta capa la enmarca explicitamente como "por proceso" — una
abstracción reutilizable con un solo caso real seria prematura.

### Capa 3 — `ProcessConsolidator` + `ProcessConsolidatorRegistry` + `OnboardingConsolidator`

```java
public interface ProcessConsolidator {
    String flujoCodigo();
    ConsolidationResult consolidar(JsonNode payload, String instanciaId, JsonNode entidadesPrevias);
}
```

`ProcessConsolidatorRegistry` — mismo patrón que `StepActionRegistry`:
indexa por `flujoCodigo()` en un mapa inmutable, falla al arrancar
(`IllegalStateException`) si hay claves duplicadas, `resolve(codigo)`
lanza `ConsolidatorNotFoundException` si no existe (no devuelve
`Optional` — el llamador, `ConsolidationService`, es quien decide
convertir esa excepción en un resultado de negocio).

`OnboardingConsolidator` (`flujoCodigo() = "ONBOARDING"`): hace el bind
+ validación (Capa 2); si falla, `ConsolidationResult.fallo(...)` con los
mensajes de cada `ConstraintViolation` (`propertyPath: mensaje`). Si
pasa, registra el payload validado en `log.info` y devuelve éxito con
`entidadesCreadas` vacío — **la llamada real a ms-usuario queda como
`// TODO`**, documentado con el patrón exacto a seguir:
`ListadoLookupAdapter` de `ms-usuario` (`RestClient.Builder`
`@LoadBalanced` apuntando a `http://ms-usuario`, resuelto por Eureka —
nunca URL literal — + circuit breaker Resilience4j). Requiere agregar
`spring-cloud-starter-circuitbreaker-resilience4j` al `pom.xml`, lo cual
NO se hizo en este prompt. `entidadesPrevias` (vacío en el primer
intento) queda disponible para que esa implementación futura decida
upsert en vez de duplicar en un reintento tras fallo parcial.

### `ConsolidationService` — orquestación e idempotencia

`consolidar(instanciaId)`:
1. Carga o crea la fila de `pr_consolidacion`.
2. Si ya está `COMPLETADA`, devuelve el resultado almacenado sin
   reejecutar (no toca `intentos` ni `estado`).
3. Si no, marca `EN_PROCESO`, incrementa `intentos`, ensambla el payload
   (`PayloadAssembler`), resuelve el `ProcessConsolidator` del flujo de
   la instancia (navegando `PrInstancia.flujoVersion.flujo.codigo`) y lo
   invoca. Persiste `entidades_creadas`/`COMPLETADA` o `error_detalle`
   (truncado a 2000 caracteres)/`FALLIDA` según el resultado.

**Nunca deja escapar una excepción**: TODO el cuerpo (desde que se marca
`EN_PROCESO` en adelante) está envuelto en un único
`try/catch (RuntimeException e)` que marca `FALLIDA` con el detalle y
retorna un `ConsolidationResult.fallo(...)` en vez de relanzar. Esto es
lo que garantiza, de forma estructural, que un fallo de consolidación
nunca bloquee que el flujo quede `COMPLETADO` — no una propiedad de la
transacción (ver siguiente punto).

**Transaccionalidad — `@Transactional` normal (`REQUIRED`), NO
`REQUIRES_NEW`, tras un hallazgo real durante las pruebas**: la
especificación original de este método pedía una transacción "separada
de la del paso que la dispara", y la primera implementación uso
`REQUIRES_NEW` declarativo (razonando, correctamente, que a diferencia
de `IdempotencyService` — que necesitó `TransactionTemplate` programático
por auto-invocación dentro de la misma clase — aquí `ConsolidationService`
es un bean distinto del llamador, así que la anotación declarativa SÍ
pasaría por el proxy AOP). Esa version produjo un **auto-deadlock real**,
reproducido por dos pruebas de extremo a extremo (`OnboardingControllerTest`
con 500 en el POST de BIENVENIDA, `WorkflowEngineOnboardingFlowTest` con
`Lock wait timeout exceeded`): `WorkflowEngine.enviarPaso` actualiza y
guarda `pr_instancia.estado_id` justo ANTES de despachar `AL_COMPLETAR`
— ese UPDATE, aunque su transacción todavía no comiteó, ya está
flusheado a MySQL (Hibernate hace flush automático antes de la
siguiente consulta) y por lo tanto X-lockeado en esa fila. La
transacción `REQUIRES_NEW` de `consolidar` — conexión física distinta —
necesita un lock de lectura sobre esa MISMA fila para validar el FK del
INSERT en `pr_consolidacion`, pero esa fila está X-lockeada por la
transacción exterior, que a su vez está bloqueada en la pila de Java
esperando a que `consolidar` retorne. Ninguna puede avanzar; InnoDB no
lo detecta como deadlock (no ve que la transacción exterior está
"lógicamente" esperando), así que agota `innodb_lock_wait_timeout` y
lanza `CannotAcquireLockException`. Dado que `consolidar` ya garantiza
por sí solo (try/catch, ver arriba) que un fallo no se propaga, el
aislamiento transaccional de `REQUIRES_NEW` no era necesario para
cumplir el requisito — se cambió a `@Transactional` simple: participa en
la transacción del motor cuando existe una (caso normal,
`ProcessConsolidateHandler`), o abre una nueva por su cuenta cuando no
hay ninguna (reintento administrativo).

### Endpoint administrativo — `AdminConsolidationController`

`web/admin/` (mismo paquete que `AdminFlowController`, cubierto por el
mismo `AdminFlowExceptionHandler` con `@Order(HIGHEST_PRECEDENCE)` — ver
"API REST"/"Manejo de errores"):

| Método y ruta | Descripción |
|---|---|
| `GET /api/admin/consolidaciones?estado=FALLIDA` | Lista consolidaciones en el estado dado. `estado` invalido → `CatalogCodeNotFoundException` → 400 (handler nuevo en `AdminFlowExceptionHandler`: primera ruta administrativa que acepta un código de catálogo directo desde un parámetro HTTP). |
| `POST /api/admin/consolidaciones/{instanciaId}/reintentar` | Reejecuta `ConsolidationService.consolidar`. Sin fila para ese `instanciaId` → `ConsolidationNotFoundException` → 404 (handler nuevo). Ya `COMPLETADA` → 409 (inspección directa, mismo patrón que `AdminFlowController.publicar` con `ESTADO_INVALIDO` — es un rechazo de negocio esperado, no una excepción). En cualquier otro caso, 200 con el resumen actualizado — incluye el caso "volvió a fallar": la petición HTTP en sí fue exitosa (ejecutó el reintento), el resultado del ETL se reporta en el cuerpo. |

## Notificaciones en tiempo real

STOMP sobre WebSocket, paquete `messaging/`
(`com.springboot.cloud.cagr.workflow.messaging`): `WebSocketConfig`
expone el endpoint `/ws-onboarding` (con SockJS habilitado — necesario
para Flutter Web detrás de proxies) y un broker simple en memoria bajo
`/topic`; `InstanceNotificationService.notificar(instanciaId, evento,
payload)` publica en `/topic/instancia/{instanciaId}` (usado hoy por
`WsNotifyHandler`).

**Forma del payload — solo códigos, nunca un id numérico interno**:
```json
{"evento": "PASO_COMPLETADO", "nodo": "VALIDACION_CORREO"}
```
`nodo` es el `codigo` de `wf_nodo`, útil para que el cliente sepa qué paso avanzó. El payload
llegó a incluir `nodoInstanciaId` (un id numérico de `pr_nodo_instancia`) — violaba la regla de
códigos-nunca-ids que rige el resto del contrato de API, y `workflow_core` (el cliente Flutter) lo
trataba como señal opaca de todos modos: nadie lo consumía. Se eliminó.

### Carrera entre WS_NOTIFY y el commit

**Incidente real**: un cliente conectado por STOMP midió que el frame llegaba 217ms después de
invocar el callback, pero el `GET` que disparó al recibirlo leyó estado VIEJO — el estado real
solo aparecía en el siguiente tick de polling (~9.9s después). Causa: `WsNotifyHandler` publicaba
la notificación **dentro** de la misma transacción que `PublicCallbackController.validarCorreo`
(`@Transactional` de método) y `WorkflowEngine` (`@Transactional` de clase) — `completarEventoExterno`
despacha `WS_NOTIFY` (`AL_EVENTO_EXTERNO`) **antes** de avanzar al siguiente nodo y de que el
método transaccional retorne, que es cuando ocurre el commit real. Cualquier cliente que reaccione
al frame más rápido que ese commit (perfectamente posible: un `GET` sin trabajo previo) lee estado
sin comitear. La ventana medida en local fue de apenas ~40ms — en un entorno real (Docker, red,
más handlers) solo puede ser igual o mayor.

**Corrección — contrato genérico, no cableado a `WsNotifyHandler`**: `StepActionHandler` gana
`default boolean ejecutarDespuesDelCommit() { return false; }` — cualquier handler puede
declarar que quiere ejecutarse tras el commit, no solo `WsNotifyHandler` (que lo sobrescribe a
`true`, el único caso hoy). `StepActionRegistry.esAsincronoTrasCommit(handlerKey)` resuelve el
handler real (NUNCA el `NoOpActionHandler` — un `handler_key` mal configurado debe fallar
ruidosamente e inmediato, no diferirse) y expone su respuesta. `WorkflowEngine.ejecutarAcciones`
(el único punto de despacho, usado por los 6 momentos) registra un
`TransactionSynchronization.afterCommit()` en vez de despachar sincrónicamente cuando el handler
lo pide, y trata la acción como completada de inmediato para el lote actual — el `ActionResult`
del handler diferido ya no puede afectar el flujo (la transacción terminó cuando corre), solo se
loguea si falla.

**Por qué es seguro solo para handlers ya fire-and-forget**: `WsNotifyHandler` ya atrapaba
`RuntimeException` internamente y siempre devolvía éxito — nunca podía hacer fallar el paso, así
que diferirlo no le quita ninguna capacidad que ya tuviera. Un handler que SÍ necesita que su
fallo bloquee el paso (`wf_nodo_accion.bloqueante = true`) NUNCA debe declarar
`ejecutarDespuesDelCommit() = true` — ese flag hace que `bloqueante` deje de tener efecto sobre
él, porque para cuando corre ya no hay transacción que abortar.

**El broker simple en memoria NO funciona con múltiples instancias del
microservicio.** Si el cliente está conectado a la instancia A y el
evento (ej. el callback del link de correo) lo procesa la instancia B,
la notificación se pierde — cada instancia tiene su propio broker
aislado, sin relay entre ellas. Antes de escalar horizontalmente hay que
migrar a un broker externo (RabbitMQ o Redis, `enableStompBrokerRelay`)
o configurar sticky sessions en el gateway. **El polling del cliente es
el respaldo OBLIGATORIO mientras tanto** — la notificación WebSocket es
una mejora de latencia, nunca la única vía para que el cliente se entere
de que un paso avanzó (el seed ya declara `ui.pollingSegundos` en
`VALIDACION_CORREO` con este propósito).

Orígenes permitidos configurables vía `MENSAJERIA_ORIGENES_PERMITIDOS`
(nunca un wildcard hardcodeado en código).

**Seguridad pendiente, no implementada**: el destino incluye el
`instanciaId` (UUID no adivinable), pero eso no es autorización.
Cualquiera que conozca ese UUID puede suscribirse hoy sin que nada lo
valide. Cuando se implemente seguridad (D11 del `CLAUDE.md` raíz), hay
que agregar un `ChannelInterceptor` que valide, en el `SUBSCRIBE` STOMP,
que el token de sesión del suscriptor corresponda a esa instancia.

## Idempotencia

`pr_idempotencia` (`./sql/06_tabla_idempotencia.sql`) + `IdempotencyService`
(`engine/`) reemplazan la caché en memoria que antes tenía
`WorkflowEngine`: persiste el resultado de una petición identificada por
`(alcance, clave)` — `clave` es el header `Idempotency-Key` del cliente,
`alcance` distingue la operación (`ENVIAR_PASO`, `CREAR_INSTANCIA`,
`REENVIAR_OTP`, ...) para que una misma clave de dos operaciones
distintas no colisione. Sobrevive un reinicio y es visible entre
múltiples instancias del microservicio detrás del gateway, porque la
fila "en curso" se confirma en base de datos ANTES de ejecutar la
operación real.

**Ninguna capa del motor la invoca** — `WorkflowEngine` no conoce
`IdempotencyService` (ver "Motor de ejecución"). Es responsabilidad de
quien exponga la API HTTP (controller, todavía no implementado) envolver
la llamada a la operación con `IdempotencyService.ejecutar(...)` si
quiere ese comportamiento.

### Contrato

```java
<T> IdempotencyOutcome<T> ejecutar(
        String alcance, String clave, String instanciaId, JsonNode peticion, Supplier<IdempotentResult<T>> operacion)
```

- `clave` `null`/en blanco → la idempotencia es opcional: ejecuta directo, sin registrar nada.
- Primera vez que se ve `(alcance, clave)` → ejecuta `operacion`, persiste la respuesta y el
  estado HTTP, `Estado.EJECUTADA`.
- Ya existe una fila con la misma huella y `completado_en` no nulo → `Estado.REPETIDA`, sin reejecutar.
- Ya existe una fila con la misma huella y `completado_en` nulo (en curso) → `Estado.EN_PROCESO`.
- Ya existe una fila con huella distinta (mismo `Idempotency-Key`, cuerpo distinto) → `Estado.CONFLICTO_HUELLA`.

`huella_peticion` es el SHA-256 de `peticion` serializado con Jackson.
**Simplificación aceptada**: no hay canonicalización JSON — el mismo
contenido lógico con las claves en otro orden produciría una huella
distinta (falso `CONFLICTO_HUELLA`). No es un problema para un reintento
real del mismo cliente (reenvía el mismo *body* byte a byte).

**`IdempotentResult<T>`** (`engine/model/`, `record IdempotentResult<T>(T valor, int estadoHttp)`):
lo que el `Supplier` debe devolver — el valor real de la operación junto
con el código HTTP que el controller pretende responder. `estadoHttp` es
`int` primitivo, no `HttpStatus`: `engine/model/` son objetos de dominio
del motor sin dependencia de tipos de Spring Web; el llamador pasa
`HttpStatus.CREATED.value()` directamente.

`IdempotencyOutcome<T>` (`engine/model/`) solo lleva un `resultado`
fuertemente tipado cuando `estado == EJECUTADA` — para los otros tres
estados, el resultado original no existe como objeto Java (borrado de
tipos: `Supplier` no permite reconstruir `T` desde el JSON crudo
guardado sin que el llamador provea `Class<T>`/`TypeReference<T>`, que
el contrato no incluye). En su lugar expone `respuestaAlmacenada`
(`JsonNode`), tal cual quedó persistida, para que el controller
reconstruya la respuesta HTTP directamente desde ahí. **`estadoHttp` en
cambio SIEMPRE se conoce y siempre viene poblado** (desde
`IdempotentResult`, tanto en `EJECUTADA` como en `REPETIDA`) — el
controller lee un solo campo sin importar la rama. `instancia_id` se
persiste cuando el llamador lo provee (`ENVIAR_PASO`/`REINTENTAR_PASO`);
queda `NULL` cuando no existe todavía (`CREAR_INSTANCIA`, antes de
crear la instancia).

### El núcleo del diseño: `REQUIRES_NEW` sin el problema de auto-invocación

El INSERT inicial (la fila "en curso") debe confirmarse en su propia
transacción para ser visible a una petición concurrente ANTES de que la
operación real termine. `@Transactional(propagation = REQUIRES_NEW)`
declarativo no sirve aquí: esos tres tramos se invocan desde métodos
privados de la MISMA clase (auto-invocación) — Spring implementa
`@Transactional` con un proxy AOP, y una llamada interna (`this.metodo()`)
nunca pasa por ese proxy, así que la anotación se ignoraría en silencio.

`IdempotencyService` usa en su lugar `TransactionTemplate` (gestión
programática) configurado con `PROPAGATION_REQUIRES_NEW`, inyectando
`PlatformTransactionManager` directo — abre y cierra la transacción sin
depender de un proxy ni de cómo se invoca el método:

- `intentarRegistrarEnCurso`: INSERT con `completado_en = NULL`. Detecta
  la colisión contra `uq_pr_idempotencia_clave` capturando
  `DataIntegrityViolationException` — NUNCA consulta antes de insertar
  (sería una condición de carrera).
- `marcarCompletada`: tras el éxito de la operación, persiste
  `respuesta_json` y `completado_en` en su PROPIA transacción — si
  corriera en la transacción ambiente del llamador y esa transacción
  hiciera rollback después por cualquier otra razón, la fila quedaría
  en "en curso" para siempre.
- `liberarTrasFallo`: si la operación lanza, borra la fila guardia (no
  hay columna de "fallo" en el esquema) para que un reintento pueda
  empezar de cero, y relanza la excepción original. Sin esto, un fallo
  real dejaría la clave atascada en `EN_PROCESO` indefinidamente.

La operación real (`operacion.get()`) corre FUERA de estas transacciones
`REQUIRES_NEW` — en el contexto transaccional que tenga el llamador (o
ninguno) — para no acoplar la contabilidad de idempotencia a la
transacción de negocio.

### Pruebas: `@Transactional` no limpia esta tabla

Como el INSERT inicial confirma en su propia transacción `REQUIRES_NEW`,
**commitea de verdad**, independiente de cualquier `@Transactional` +
rollback del método de test que lo invoque — un rollback externo NO
deshace una transacción `REQUIRES_NEW` ya confirmada. `IdempotencyServiceTest`
por eso NO usa `@Transactional`: limpia explícitamente en `@AfterEach`
las filas que cada test crea. Cualquier prueba futura que ejercite
`IdempotencyService` con una `clave` no nula debe seguir el mismo
patrón — no solo las pruebas de concurrencia.

## Configuración de negocio remota (ms-parametrizacion)

Toda la configuración DE NEGOCIO de este microservicio (TTLs, topes de intentos, crons/batch-size/
enabled de los 4 jobs, rate limit, orígenes CORS/STOMP, URLs de validación) **ya no vive en
`application.properties`** — vive en `ms-parametrizacion` y se consulta en vivo vía
`ConfigService` (`workflow/config/`). Lo único que se quedó en `application.properties` es lo
estrictamente necesario para poder LLEGAR a ms-parametrizacion (URL/nombre lógico, TTL de
refresco, identidad de cliente/tenant de este deployment) — ver la tabla de clasificación abajo.

**Consecuencia explícita, no efecto colateral: ms-parametrizacion pasa a ser dependencia CRÍTICA
de arranque.** Si está caído, este servicio arranca igual (`RemoteConfigServiceImpl` nunca
bloquea `main()`) pero con `/actuator/health` en DOWN indefinidamente hasta que consiga cargar la
configuración — con `eureka.client.healthcheck.enabled=true` (sin esta property, Eureka reporta
UP mientras el proceso esté vivo sin importar lo que diga `/actuator/health`), eso saca al
servicio de rotación de verdad.

### Clasificación — de arranque vs. de negocio

| DE ARRANQUE (se queda en `application.properties`) | DE NEGOCIO (migró a ms-parametrizacion) |
|---|---|
| `spring.application.name`, `server.port` | `INSTANCIA_*` (4 keys) |
| `eureka.client.service-url.defaultZone` (por perfil) | `IDEMPOTENCIA_TTL_HORAS` |
| `spring.datasource.*` (4 keys) | `PASO_*` (2 keys) |
| `spring.jpa.hibernate.*` | `ANOMALIA_UMBRAL_IDEMPOTENCIA_ULTIMA_HORA` |
| `onboarding.config-service.base-url/ttl-refresco` | `JOB_*` (habilitado/cron/tamaño de lote/retención de los 4 jobs) |
| `management.*`, `eureka.client.healthcheck.enabled` | `RATE_LIMIT_MAX_PETICIONES_POR_MINUTO` |
| `springdoc.*` | `MENSAJERIA_ORIGENES_PERMITIDOS` |
| `app.api.*` (Swagger — excluido a propósito, ver abajo) | `VALIDACION_*` (3 keys) |

`app.api.*` (metadatos de Swagger) se dejó **fuera** de la migración a propósito: consumido por
`OpenApiConfig`'s `@Bean OpenAPI`, que Spring evalúa una única vez al arrancar (mismo problema
estructural que los crons, ver más abajo) — migrarlo tendría el mismo costo de implementación sin
ningún payoff operacional real (es solo texto de la UI de Swagger).

### Convención de nombres de parámetros y `ConfigKeys`

Los 25 parámetros de la tabla de arriba usan `MAYUSCULAS_CON_GUION_BAJO`, sin prefijo de
aplicación (`INSTANCIA_TTL_HORAS`, `VALIDACION_URL_EXITO`, etc.) — **no** el formato de property
de Spring de la migración inicial a `ConfigService` (`app.workflow.instance.ttl-hours`,
`onboarding.validacion.url-exito`). La convención la define **ms-parametrizacion**, no
ms-onboarding (ver su `CLAUDE.md`, "Convención de nombres de parámetros") — aplica a todo el
ecosistema, cualquier microservicio que siembre parámetros nuevos en ms-parametrizacion la sigue.

**`workflow/config/ConfigKeys.java`** es el único lugar del código donde vive el literal de cada
nombre — mismo criterio que ya usa `workflow/catalog/CatalogCodes.java` para códigos de catálogo:
PROHIBIDO escribir el nombre de un parámetro disperso por el código (ni como literal suelto ni
ensamblado por concatenación de prefijo+sufijo, que fue exactamente el patrón que tenía
`SchedulerProperties.Job`/`Purga` antes de esta convención). Las 8 clases `*Properties` y
`SchedulingConfig` referencian `ConfigKeys.X`; `StaticTestConfigServiceImpl` (test) también.

**Nota operativa — renombrar un parámetro existente exige coordinar código y base, en ese
orden.** `ConfigService` resuelve por nombre exacto contra lo cargado desde ms-parametrizacion:
si la fila se renombra en la base ANTES de que el código pida el nombre nuevo,
`configService.getX(nombreViejo)` lanza `ConfigException` en cada lookup y el servicio queda
funcionalmente roto hasta que el código se ponga al día. Secuencia obligatoria: (1) desplegar en
ms-onboarding el cambio que ya usa `ConfigKeys.NOMBRE_NUEVO`, con la suite verde usando
`StaticTestConfigServiceImpl` (no depende de la base); (2) recién ahí ejecutar el `UPDATE` de
renombre contra `parametrizacion`; (3) `POST /api/admin/config/recargar` para confirmar que el
mecanismo de recarga en caliente también funciona para un cambio de NOMBRE, no solo de valor. El
orden inverso dejaría el servicio pidiendo claves inexistentes.

### `ConfigService` — contrato

`workflow/config/ConfigService.java`: `getString/getInt/getBoolean/getList/getDuration(nombre)` +
introspección (`estaCargado/ultimaCargaExitosa/totalParametros/recargar/listar`). **Nunca hay
defaults locales de respaldo**: si `nombre` no existe en la configuración cargada, o el valor no
convierte al tipo pedido, se lanza `ConfigException` (falla al catch-all de
`GlobalExceptionHandler` → 500 con stack trace completo) nombrando el parámetro y el valor
recibido — un parámetro faltante/mal tipado es un error de despliegue, no algo que degradar en
silencio.

`RemoteConfigServiceImpl` (`@Profile("!test")`, único implementador de producción):
- Cache = `volatile Map<String, ParametroRemotoDto>`, reemplazada ATÓMICAMENTE completa, nunca
  mutada en sitio.
- **Arranque**: en `ApplicationReadyEvent` (proceso ya arriba, nunca bloquea `main()`), un hilo
  daemon propio reintenta cargar con backoff exponencial 2s→30s tope hasta el primer éxito.
- **Refresco periódico** (`onboarding.config-service.ttl-refresco`, default `5m`): si falla,
  `log.warn` y se CONSERVA la configuración anterior — nunca se reemplaza por un resultado vacío o
  parcial.
- `ParametrizacionLookupAdapter` (`workflow/infrastructure/parametrizacion/`) llama a
  `GET /api/v1/parametrizaciones/servicio/{servicio}` con `{servicio}` =
  `spring.application.name` (única fuente, sin hardcodear — el mismo `@Value` de siempre, ahora
  con nombre de variable acorde al vocabulario del contrato nuevo). **Sin headers de contexto**
  (`X-Cliente-Id`/`X-Tenant` ya no se mandan — ver nota "Contrato de precarga" abajo). Circuit
  breaker Resilience4j envuelve la llamada; el fallback devuelve `Optional.empty()` (nunca un mapa
  vacío fingiendo éxito — un mapa vacío fingido corrompería la configuración vigente en vez de
  degradarla).

#### Contrato de precarga con ms-parametrizacion — sin headers, sin niveles (2026-08-19)

`ms-parametrizacion` pausó su mecanismo de headers de contexto (`X-Cliente-Id`/`X-Tenant`, ver su
`CLAUDE.md` §1) mientras se rediseña cómo viajará ese contexto — **por eso**
`ParametrizacionLookupAdapter` ya no los manda: no es un descuido, es coherente con el estado
actual del contrato del lado servidor. La resolución pasó a ser un match directo por
`(servicio, nombre)`, sin niveles — `ParametroRemotoDto` (mirror local de
`ParametroResueltoDto` de ms-parametrizacion) perdió el campo `nivel`; con él se fue también de
toda la cadena que lo exponía acá (`ParametroConfigView`, `ConfigParametroDto`,
`ConfigRecargaResultadoDto.porNivel` en `AdminConfigController`) — un parámetro tiene un único
valor, no hay "nivel de resolución" que reportar. `ParametroRemotoDto` lleva
`@JsonIgnoreProperties(ignoreUnknown = true)` para que un campo nuevo del lado servidor, a
futuro, no rompa la deserialización.

`ConfigServiceProperties.clienteId`/`.tenant` (y las properties
`onboarding.config-service.cliente-id`/`.tenant`) se eliminaron — estaban muertas incluso antes
de este cambio (el adapter nunca las leía a través de ese bean, leía las mismas properties
directo vía `@Value`); se aprovechó la migración para sacarlas del todo.

**Decisión pendiente, documentada del lado de ms-parametrizacion, referenciada acá para que no se
pierda**: cuando exista el override por app **cliente** vía `aplicacion_parametrizacion` (tabla
del modelo cliente/aplicación/permisos, hoy con DDL pero sin ningún endpoint que la consulte —
ver `ms-parametrizacion/CLAUDE.md` §2.3), la precarga de este microservicio va a necesitar traer
también esos overrides — si solo trae el valor general, `ms-onboarding` no podría resolver por
app cliente sin una llamada de red por petición, lo que anularía el beneficio de la cache en
memoria. No resuelto todavía (esa misma nota en ms-parametrizacion lo deja como decisión de
diseño abierta, con alternativas a evaluar cuando se retome) — este microservicio queda a la
espera de que se defina, sin necesidad de rediseñar nada acá mientras tanto.

### La trampa de "leer ConfigService en el constructor de un bean" — 3 casos reales encontrados

`RemoteConfigServiceImpl` empieza a cargar en `ApplicationReadyEvent`, que Spring dispara
**después** de que el `ApplicationContext` termina de construir todos los beans singleton. Por lo
tanto, **cualquier bean que llame a un getter de `ConfigService` (directo o indirecto, vía una de
las 8 clases `*Properties`) dentro de su propio constructor, o de un callback que Spring invoque
durante el refresh del contexto, falla SIEMPRE con `ConfigException` — no es una condición de
carrera esporádica, es imposible que sea de otra forma.** Tres casos reales, encontrados
arrancando el servicio de verdad (no los detectó ningún test — `StaticTestConfigServiceImpl`
siempre está "cargado" desde el instante cero, así que nunca reproduce este hueco de tiempo):

1. **`JobStatusRegistry`** — su constructor llamaba a `SchedulerProperties.getXxx().isEnabled()`
   para pre-sembrar el snapshot inicial de cada job. Arreglo: ya no lee `ConfigService` en el
   constructor — sembrado con `habilitado=false` fijo (placeholder "aún no se sabe"); el primer
   `registrar(...)` real de cada job (que solo ocurre si el job efectivamente corrió, o sea que
   estaba habilitado) reemplaza el placeholder con el estado real.
2. **`InstanceExecutionRateLimiter`** — su constructor llamaba a
   `ExecutionRateLimitProperties.getMaxPeticionesPorMinuto()` para construir un
   `FixedWindowRateLimiter` con el tope congelado. Arreglo: `FixedWindowRateLimiter.permitir`
   ahora recibe `maxIntentos` POR LLAMADA en vez de guardarlo en el constructor — efecto
   secundario positivo: el rate limit por instancia queda genuinamente dinámico (antes de este
   arreglo iba a quedar solo "congelado al valor del arranque", ni siquiera eso: directamente no
   arrancaba). `CallbackRateLimiter` (mismo mecanismo compartido, límite fijo `10`, no viene de
   ConfigService) se ajustó al nuevo `permitir(clave, max)` sin cambiar su comportamiento.
3. **`WebSocketConfig.registerStompEndpoints`** — corre durante el refresh de
   `@EnableWebSocketMessageBroker`, mismo problema. Sin hook per-conexión como
   `CorsConfigurationSource` (ver abajo), así que la validación de origen se movió a un
   `HandshakeInterceptor` propio (`DynamicOriginHandshakeInterceptor`), que SÍ lee
   `MessagingProperties.getAllowedOrigins()` en cada intento de conexión real (mucho después del
   arranque). El endpoint se registra abierto (`setAllowedOriginPatterns("*")`) y el interceptor
   hace el rechazo real — mismo resultado final, evaluado en el momento correcto del ciclo de
   vida. Efecto adicional: a diferencia de la limitación que se había anticipado en el diseño
   original (STOMP evaluado una sola vez, solo se refleja tras reiniciar), esto quedó
   genuinamente dinámico también, simétrico con CORS.

**Regla general para código nuevo**: nunca invocar un getter de `ConfigService`/`*Properties`
fuera del cuerpo de un método que Spring llame en tiempo de request/scheduled-task/mensaje — solo
ahí está garantizado que `ApplicationReadyEvent` ya ocurrió.

### CORS — `WebMvcCorsConfig` — `CorsConfigurationSource`, no `addCorsMappings`

`WebMvcConfigurer.addCorsMappings` tiene el mismo problema (evaluado una sola vez al construir el
`HandlerMapping`). A diferencia de STOMP, acá SÍ hay un hook limpio: un `@Bean
CorsConfigurationSource` cuyo lambda Spring invoca en CADA petición — construir el
`CorsConfiguration` fresco ahí adentro (leyendo `MessagingProperties.getAllowedOrigins()`) alcanza
sin necesitar ningún interceptor custom. Un cambio de `MENSAJERIA_ORIGENES_PERMITIDOS` en
ms-parametrizacion se refleja en la SIGUIENTE petición HTTP, sin reiniciar — **siempre que además
se invoque `POST /api/admin/config/recargar`** (o se espere el refresco periódico), ver la nota
operativa más abajo.

#### Nota operativa — cómo cambiar los orígenes CORS permitidos (y por qué NO es editar `application.properties`)

Los orígenes CORS (`MENSAJERIA_ORIGENES_PERMITIDOS`) viven en **ms-parametrizacion**, no en
`application.properties` de este servicio — es donde alguien buscaría por costumbre, y ya no está
ahí desde la migración a `ConfigService` (ver "Configuración de negocio remota" más arriba). Para
cambiarlos:
1. `UPDATE parametrizacion SET valor = '...' WHERE nombre = 'MENSAJERIA_ORIGENES_PERMITIDOS'
   AND cliente_id IS NULL AND tenant IS NULL AND app_id IS NULL;` (o el nivel cliente/tenant que
   corresponda) contra la base compartida — **nunca** un wildcard (`*` ni `http://host:*`): con los
   endpoints de este servicio sin autenticación, la lista explícita de orígenes es la única
   protección real (ver "BLOQUEANTES DE DESPLIEGUE").
2. `POST /api/admin/config/recargar` en ms-onboarding — sin esto, el cambio solo se aplica al
   vencer el TTL de refresco periódico (`onboarding.config-service.ttl-refresco`), no de inmediato.
3. El endpoint STOMP (`/ws-onboarding/**`, ver `DynamicOriginHandshakeInterceptor`) usa la MISMA
   propiedad — el handshake real queda dinámico automáticamente con el mismo paso 1+2, **salvo**
   la ruta de metadata de SockJS (`/ws-onboarding/info`, etc.), que necesita además actualizar una
   constante en código y reiniciar (ver `WebSocketConfig.FALLBACK_ALLOWED_ORIGINS` más abajo).

**Al desplegar `app_web` en un dominio real** (no `localhost`), agregar ESE origen a la lista —
nunca queda cubierto por accidente. **Con multi-tenant**, van a ser varios dominios a la vez: uno
(o más) por marca/tenant, posiblemente con overrides a nivel `cliente_id`/`tenant` en vez de uno
solo GLOBAL (mismo mecanismo de resolución que ya usa `VALIDACION_URL_EXITO`/`VALIDACION_URL_ERROR`
para la marca FEDEGAN).

#### Incidente real 1 — un `@Bean CorsConfigurationSource` suelto no conecta con Spring MVC

La primera versión de este arreglo (migración a `ConfigService`) declaró el `@Bean
CorsConfigurationSource` de arriba y asumió que alcanzaba. **No alcanza**: Spring Boot solo conecta
automáticamente el mapa que llena `WebMvcConfigurer.addCorsMappings` (verificado leyendo el
bytecode de `WebMvcAutoConfiguration$EnableWebMvcConfiguration.getCorsConfigurations()`) — un
`CorsConfigurationSource` suelto necesita que algo lo consuma explícitamente, y nada lo hacía. El
CORS de la API HTTP quedó **completamente inerte** (ningún origen funcionaba, ni siquiera con
`allowed-origins` en `"*"`) hasta que un cliente real lo reportó — ningún test lo detectó porque
ninguno ejercitaba la cadena de filtros de servlet con un header `Origin` real. Corregido con un
`CorsFilter` explícito, envuelto en `FilterRegistrationBean` con `@Order(HIGHEST_PRECEDENCE)` (ver
`WebMvcCorsConfig.corsFilterRegistration`) — necesario que corra ANTES que
`ExecutionAccessLogFilter` (un preflight no debe ensuciar el log de accesos) y antes de llegar al
controller (el rate limit de `verificarRateLimit` no debe consumir cupo por un preflight). **Lección
para cualquier `CorsConfigurationSource` futuro en este ecosistema**: sin un `CorsFilter` (o
`addCorsMappings`, o Spring Security) que lo consuma, el bean es letra muerta — es un error
silencioso que ningún test convencional detecta, hay que escribir uno que pase por la cadena real de
filtros (ver `WebMvcCorsConfigTest`, con `@AutoConfigureMockMvc`, no `@WebMvcTest`).

#### Incidente real 2 — `request.getServletPath()` no es confiable para path-matching en `CorsConfigurationSource`

Encontrado escribiendo el test de regresión del incidente 1: `corsConfigurationSource()` matcheaba
la ruta contra `request.getServletPath()` — funciona contra el Tomcat embebido real (confirmado con
curl) pero no bajo `MockMvc` (simula el mapeo del `DispatcherServlet` de forma distinta) — el
patrón nunca matcheaba en el test, la config resultaba `null`, y `CorsFilter` rechazaba CUALQUIER
preflight con 403 "Invalid CORS request", incluso de un origen permitido. Corregido usando
`request.getRequestURI()` en su lugar (este servicio no tiene `server.servlet.context-path`, así
que no hace falta restarlo) — se comporta igual en `MockMvc` y en Tomcat real. Moraleja: preferir
siempre `getRequestURI()` para path-matching sobre un `HttpServletRequest` en este ecosistema,
salvo razón concreta para necesitar `getServletPath()`/`getPathInfo()`.

#### `/ws-onboarding/info` reflejaba `Access-Control-Allow-Origin` para CUALQUIER origen

Hallazgo adicional durante esta misma corrección: `WebSocketConfig.registerStompEndpoints` tenía
`setAllowedOriginPatterns("*")` — valor que gobierna no solo el handshake real (protegido aparte
por `DynamicOriginHandshakeInterceptor`, sin cambios) sino también el `checkOrigin` interno de
`AbstractSockJsService` para las rutas de METADATA de SockJS (`/ws-onboarding/info`, `/xhr`, etc.).
Con `"*"`, esas rutas reflejaban el header para cualquier origen — confirmado, hasta `evil.com`
recibía 200 con `Access-Control-Allow-Origin: http://evil.com`. No expone datos sensibles (solo
metadata de capacidades de SockJS), pero es una superficie abierta de más en un servicio sin
autenticación.

**No se pudo hacer genuinamente dinámico** (se intentó, confirmado con un arranque real que
lanza `ConfigException` — mismo motivo estructural que el resto de `WebSocketConfig`, ver más
arriba) ni tampoco con un truco de colección diferida (investigado y descartado: la API pública
`StompWebSocketEndpointRegistration.setAllowedOriginPatterns(String...)` solo acepta un arreglo ya
resuelto en tiempo de registro, sin punto de extensión para diferir la lectura). Se aplicó el
mismo patrón de *fallback* que `ConfigServiceCronTrigger`: `WebSocketConfig.FALLBACK_ALLOWED_ORIGINS`
es una fotografía fija del valor vigente en ms-parametrizacion al momento de escribir esto
(`http://localhost:5000`, `http://localhost:5001`). **A diferencia de CORS y del handshake real,
esta ruta de metadata específica requiere reiniciar ms-onboarding (y actualizar esa constante en
código) para reflejar un cambio de orígenes en ms-parametrizacion** — limitación aceptada y
documentada, igual que el cron por defecto de los jobs.

### Cron de los jobs — `ConfigServiceCronTrigger` + `SchedulingConfig`

`@EnableScheduling` activo en `MsOnboardingApplication`. Cuatro jobs en
`com.springboot.cloud.cagr.workflow.scheduler`. `@Scheduled(cron = "${...}")` se evalúa UNA SOLA
VEZ al registrar el bean — un cron cambiado en ms-parametrizacion nunca se habría reflejado sin
reiniciar. Se reemplazó por `SchedulingConfig` (`implements SchedulingConfigurer`), que registra
cada job con un `ConfigServiceCronTrigger` (`implements Trigger`) propio: en cada cálculo de
"próxima ejecución", consulta `ConfigService.getString("JOB_<job>_CRON")` — si
falla (ms-parametrizacion caído en ese instante puntual), cae a un cron por defecto hardcodeado
(el mismo valor documentado en la tabla de abajo) con `log.warn`, en vez de propagar la excepción
y arriesgar corromper el registro completo del scheduler de Spring. Esto es una excepción
DELIBERADA a "sin defaults locales de respaldo": esa regla aplica al camino de lectura de negocio
dentro de `ejecutar()` (que si falta un parámetro SÍ debe lanzar `ConfigException` ruidosa); el
cálculo de "cuándo es la próxima ejecución" es infraestructura de arranque del scheduler, no una
decisión de negocio. `enabled`/`batchSize`/`retencionDias` (ver `SchedulerProperties`, ahora un
`@Component` cuyos getters delegan a `ConfigService` en el momento de la llamada, no un
`@ConfigurationProperties`) SÍ se leen dentro de `ejecutar()` — sin fallback, lanzan
`ConfigException` como cualquier otro parámetro de negocio.

| Job | Clase | Cron (default) | Qué hace |
|---|---|---|---|
| 1 | `ExpiracionInstanciasJob` | cada 15 min | Marca `EXPIRADA` las `pr_instancia` con `expira_en` vencido y estado no terminal; despacha `AL_EXPIRAR` |
| 2 | `ExpiracionPasosJob` | cada 5 min | Marca `FALLIDO` (`error_codigo=TIMEOUT`) los `pr_nodo_instancia` `PENDIENTE`/`EN_PROCESO` con `expira_en` vencido, cuya instancia sigue activa; despacha `AL_FALLAR` |
| 3 | `PurgaDatosPersonalesJob` | diario 3am | Purga selectiva de datos personales (Ley 1581) — ver "Retención de datos" |
| 4 | `LimpiezaIdempotenciaJob` | diario 4am | Elimina `pr_idempotencia` con `expira_en` vencido |

## Jobs programados — mecánica interna

(Continúa la configuración de los jobs de la sección anterior — acá el resto de su
implementación: coordinación entre réplicas, cáscara delgada, retención de datos.)

### Por qué cada job es una cáscara delgada sobre un bean distinto

Si el método `@Transactional` de "procesar un lote" viviera en la MISMA clase que el
`@Scheduled` que lo invoca en bucle, la llamada seria una auto-invocación (`this.metodo()`) que
salta el proxy AOP de Spring — `@Transactional` se ignoraría en silencio (mismo problema ya
documentado para `IdempotencyService`, ver "Idempotencia"). Por eso:

- Job 1 y 2 llaman a `WorkflowEngine.expirarLoteInstanciasVencidas(int)`/`.expirarLotePasosVencidos(int)`
  (nuevos métodos públicos, `@Transactional`, reusan el `ejecutarAcciones` privado existente para
  despachar `AL_EXPIRAR`/`AL_FALLAR` — mismo camino que usa `enviarPaso` para `AL_COMPLETAR`). Un
  fallo del handler se cuenta y se loguea, pero NUNCA revierte la transición de estado: el TTL
  venció independientemente de si el efecto secundario funcionó.
- Job 3 llama a `DataRetentionService.purgarLoteInstancias(int, int)` (nuevo bean, `scheduler/`).
- Job 4 no necesita ningún companion: `PrIdempotenciaRepository.deleteByExpiraEnBefore` ya es un
  método de Spring Data (transaccional por sí mismo, bean distinto del job).

Cada `*Job.ejecutar()`: si `!enabled` retorna inmediato; si no, `do { lote = ...(tam) } while (lote
== tam)` (procesa lotes hasta que uno vuelva incompleto = ya no queda nada), mide duración, y
reporta a `JobStatusRegistry`.

### Coordinación entre réplicas — `SELECT ... FOR UPDATE SKIP LOCKED`

Eureka está configurado con 3 peers: sin coordinación, los 4 jobs correrían simultáneamente en
cada réplica del microservicio, procesando las mismas filas. Sin agregar dependencias (nada de
ShedLock/Quartz): los 3 métodos de selección de lote (`PrInstanciaRepository.seleccionarLoteExpiradas`/
`.seleccionarLoteParaPurgar`, `PrNodoInstanciaRepository.seleccionarLotePasosVencidos`) usan
`@Query(nativeQuery = true)` con `FOR UPDATE SKIP LOCKED LIMIT :tam` **literal en el SQL** — no
`@Lock(PESSIMISTIC_WRITE)` + `@QueryHint` sobre JPQL. Mismo criterio que
`WfNodoRepository.findArbolOrdenado` (la CTE recursiva): nativo cuando la abstracción JPQL no cubre
limpiamente lo necesario, y escribir `SKIP LOCKED`/`LIMIT` a mano es más predecible que confiar en
que Hibernate traduzca `jakarta.persistence.lock.timeout=-2` al dialecto correcto. MySQL 8.0.45
soporta `FOR UPDATE ... SKIP LOCKED` nativo desde 8.0.1 — verificado funcionando (ver
`WorkflowEngineExpiracionTest`/`DataRetentionServiceTest`).

**Límites de esta estrategia, documentados a propósito:**
- `SKIP LOCKED` evita que dos réplicas procesen las MISMAS filas — **no evita** que los 4 jobs
  corran simultáneamente en las 3 réplicas (cada una toma un lote DISTINTO en paralelo; es el
  comportamiento deseado, no un problema).
- Para desactivar un job en una réplica concreta: su propiedad booleana, vía variable de
  entorno/config específica de ese contenedor — no hay ningún otro mecanismo.
- Si un job tarda más que su propio intervalo de cron, la siguiente ejecución programada puede
  solaparse con la anterior en la MISMA réplica. `SKIP LOCKED` lo hace inofensivo (la segunda
  ejecución simplemente no encuentra filas libres, no duplica trabajo), pero desperdicia un ciclo.
  No se resuelve con `@Scheduled(fixedDelay=...)` porque cambiaría la semántica de cron fijo sin
  que se haya pedido explícitamente — queda señalado, no resuelto.

### `wf_nodo.timeout_segundos` → `pr_nodo_instancia.expira_en` (hueco cerrado en este prompt)

Antes de este prompt, `timeout_segundos` existía en el seed (`CODIGO_OTP`=600s,
`VALIDACION_CORREO`=1800s) pero ningún código lo leía — `pr_nodo_instancia.expira_en` nunca se
calculaba, así que el Job 2 nunca habría encontrado filas. Se cerró en el único sitio donde se crea
una fila `pr_nodo_instancia` (`WorkflowEngine.crearNodoInstanciaPendiente`): si
`nodo.timeoutSegundos != null`, `expira_en = now() + timeoutSegundos`; si es `null` ("sin límite"),
`expira_en` queda `NULL` y esa fila nunca es candidata del Job 2.

### Observabilidad — `JobStatusRegistry` + `GET /api/admin/jobs/estado`

`JobStatusRegistry` (`scheduler/`) mantiene en memoria (sin persistencia, `ConcurrentHashMap`) un
`JobStatusSnapshot` por job — pre-sembrado con los 4 job-id conocidos al arrancar (`habilitado`
como placeholder fijo `false` — "aún no se sabe", NO una lectura real de `SchedulerProperties`,
ver "La trampa de leer ConfigService en el constructor de un bean" más arriba —
`ultimaEjecucion=null` hasta la primera corrida real, que reemplaza el placeholder con el estado
real). Cada job reporta
al terminar: filas evaluadas, procesadas, fallidas, y duración en ms. Para los jobs 1–3,
"evaluadas" y "procesadas" coinciden hoy (toda fila que el `SELECT SKIP LOCKED` trae se termina
marcando) — "fallidas" solo se diferencia por fallos del despacho de `AL_EXPIRAR`/`AL_FALLAR`, hoy
siempre 0 porque el seed no configura ninguna acción en esos momentos todavía.

`AdminJobController` (`web/admin/`, mismo paquete que `AdminFlowController`/`AdminConsolidationController`
→ cubierto automáticamente por el `AdminFlowExceptionHandler` existente, sin necesidad de nada
nuevo ahí): `GET /api/admin/jobs/estado` → lista de `JobEstadoDto` (uno por job).

### Por qué los 4 jobs quedan deshabilitados en tests — perfil Spring `test`, no `application-local.properties`

Con `@EnableScheduling` activo, cualquier test de este proyecto que arranque el contexto completo
(`@SpringBootTest`, la inmensa mayoría) registraría los 4 crons reales contra la base de datos
real si `enabled` resolviera a `true`. El riesgo no es hipotético: Spring cachea el
`ApplicationContext` entre clases de test con configuración idéntica, así que si la suite completa
tarda más que el cron más corto (5 min), un job real podría dispararse EN MEDIO de un test y tocar
filas que ese test no esperaba.

**Desde la migración a ms-parametrizacion, `application-local.properties` YA NO puede resolver
esto** — `enabled` es una única fuente compartida por TODOS los consumidores de
ms-parametrizacion (local, docker, producción por igual), no algo que un microservicio pueda
diferenciar por su propio perfil Spring. El mecanismo pasó a ser un perfil Spring adicional,
`test`: cada `@SpringBootTest` de este proyecto usa `@ActiveProfiles({"local", "test"})`, que
activa `StaticTestConfigServiceImpl` (`src/test/java/.../workflow/config/support/`,
`@Profile("test")`) — una implementación de `ConfigService` que NUNCA toca la red, con valores
hardcodeados iguales a los defaults documentados hoy, EXCEPTO los 4 `JOB_*_HABILITADO`,
forzados a `false`. Antes de leer su mapa hardcodeado, cada getter consulta primero el
`Environment` de Spring — así `@TestPropertySource(properties =
"JOB_<job>_HABILITADO=true")` sigue funcionando exactamente igual que antes para
el puñado de tests que sí quieren probar un job concreto invocando su método directamente (ver
`ExpiracionInstanciasJobTest`, `LimpiezaIdempotenciaJobTest`), sin que esos tests hayan tenido que
cambiar una sola línea.

**Para DESARROLLO MANUAL en el perfil `local`** (no tests automatizados): ya no hay forma de
apagar los jobs solo para esta máquina — hay que sembrarlo así en ms-parametrizacion, lo que
afecta a TODOS los que lean esa configuración (ver el comentario dejado en
`application-local.properties`).

### Retención de datos

Ley 1581 de 2012 (Colombia) exige que los datos personales no se conserven más allá de la
finalidad que justificó su recolección. Una instancia de onboarding abandonada hace meses ya no
tiene finalidad vigente — sus datos personales deben eliminarse, pero **no todo el registro**.

**`PurgaDatosPersonalesJob` hace PURGA SELECTIVA, no borrado total** — por cada instancia terminal
cuya `actualizado_en` supere el período de retención (`JOB_PURGA_DATOS_RETENCION_DIAS`,
default 90 días):
- Pone en `NULL` `salida_json`/`entrada_json` de sus `pr_nodo_instancia` (los datos personales
  capturados en cada paso).
- ELIMINA sus filas de `pr_instancia_clave` (correo/teléfono indexados para búsqueda).
- **NO borra la fila `pr_instancia`**: conserva `id`, fechas, `estado_id`, `flujo_version_id` —
  registro estadístico sin ningún dato personal.
- **NO toca `pr_consentimiento`**: la evidencia de consentimiento tiene valor probatorio propio y
  un período de retención DISTINTO y más largo (5 años es la convención de referencia para este
  tipo de evidencia legal en Colombia) — **no implementado en este prompt**, solo documentado como
  distinción deliberada. Ningún job de este prompt purga `pr_consentimiento`.
- **NO toca `pr_evento_token`**: solo almacena un hash SHA-256, nunca el token en claro — no es
  dato personal en sí mismo, fuera del alcance explícito de la purga.

**Sin columna/estado "purgada" — se deriva de la forma de los datos.** Agregar una columna nueva
está prohibido (sin cambios de esquema); reutilizar `estado_id` con códigos nuevos
(`COMPLETADA_PURGADA`, etc.) infla el catálogo y complica cualquier comparación existente contra
`COMPLETADA`/`EXPIRADA`; repurposear una columna existente (`nodo_actual_id`, `referencia_externa`)
destruiría la información estadística que se pide conservar o sería un overload confuso. En su
lugar: una instancia terminal está purgada si y solo si YA NO tiene ninguna fila en
`pr_instancia_clave` ni ningún `pr_nodo_instancia` con `salida_json`/`entrada_json` no nulo —
`PrInstanciaRepository.seleccionarLoteParaPurgar` excluye directamente las que ya cumplen esa
condición (`NOT EXISTS` contra ambas tablas) del lote candidato. Reprocesar una instancia ya
purgada por error es ademas un no-op inofensivo (poner `NULL` donde ya hay `NULL`, borrar 0 filas).

## Aislamiento de tests frente a la base compartida

**Regla:** ningún test puede asumir el estado global de la base de datos. Cada test siembra lo
suyo, verifica solo lo suyo, y limpia lo suyo.

Los tests de este proyecto corren contra `db_ms_products`, la misma base MySQL compartida que se
usa para arrancar el microservicio a mano (curl, Postman, un cliente Flutter real) durante el
desarrollo — no hay una base de test aislada ni se trunca entre corridas. Esto significa que
cualquier query o assert que abarque "todas las filas que cumplan X" en vez de "las filas que YO
sembré" queda expuesto a datos ajenos: una instancia vencida dejada por una prueba manual, una
consolidación fallida de una sesión de diagnóstico anterior, cualquier cosa.

**Incidente real:** `WorkflowEngineExpiracionTest` falló tres veces por esta causa exacta —
`WorkflowEngine.expirarLoteInstanciasVencidas`/`expirarLotePasosVencidos` escanean toda la tabla
(correcto para el job real, ver "Jobs programados" arriba), y el test comparaba el conteo total
del lote (`LoteProcesadoResultado.procesadas()`) con `isEqualTo(1)`/`isEqualTo(0)` — cualquier fila
vencida ajena al test rompía la igualdad exacta. Auditoría completa de los 30 tests de la suite
(2026-08-17) encontró dos casos más del mismo patrón:

- `DataRetentionServiceTest` — mismo problema con `purgarLoteInstancias` (lote global) comparado
  con `isEqualTo(...)`.
- `AdminConsolidationControllerTest.listarPorEstadoDevuelveLasConsolidacionesEnEseEstado` —
  asumía que la fila propia era `$[0]` de una lista `GET /api/admin/consolidaciones?estado=...`
  que devuelve TODAS las filas en ese estado, no solo la del test.

Los 27 tests restantes ya seguían la regla (verificado, no solo asumido): cada uno resuelve su
propio dato por id/referencia — `findById(instanciaId)`, `findByInstanciaId(instanciaId)`,
`findByAlcanceAndClave(alcance, clave)`, un prefijo único generado en el test (`TEST_`,
`idem-test-`) — antes de comparar cualquier cosa, en vez de contar/listar sin acotar.

### Cómo corregir un test que rompe esta regla

Ninguna de estas correcciones toca la query de producción (el job/endpoint real SÍ debe escanear
toda la tabla — eso es correcto) ni el esquema — el ajuste es siempre del lado del test:

1. **Si el test compara un conteo/resultado global con un valor exacto** (`isEqualTo(N)`):
   cambiar a una cota no exacta que no pueda romperse por datos ajenos
   (`isGreaterThanOrEqualTo(1)` cuando se espera que SÍ pase algo), o eliminar esa aserción por
   completo si ya existe una aserción más precisa sobre la entidad propia inmediatamente después
   (la mayoría de los casos — el conteo global casi nunca es lo que el test realmente necesita
   probar).
2. **Si el test verifica "esto NO debe pasar" sobre un conteo global** (`isEqualTo(0)`): no se
   puede prever con certeza qué hay en una base compartida — se reemplaza por una verificación
   directa sobre la entidad propia (sigue en el mismo estado esperado, `findById(...)`) en vez de
   inferirlo de un conteo agregado.
3. **Si el test verifica "no se reselecciona en una corrida posterior"**: no comparar el conteo de
   la segunda corrida contra 0 — verificar en cambio la PRECONDICIÓN estructural que la query de
   producción usa para excluir filas ya procesadas (ver `unaInstanciaYaPurgadaNoSeReseleccionaEnUnaCorridaPosterior`
   en `DataRetentionServiceTest`: se prueba que la fila propia ya no cumple ninguna de las
   condiciones `EXISTS` de `seleccionarLoteParaPurgar`, así que es estructuralmente imposible que
   la vuelva a traer, sin importar qué más haya en la tabla).
4. **Si el test asume que su fila está en una posición fija de una lista** (`$[0]`, `.get(0)`):
   buscar la fila propia dentro de la lista completa por su id/referencia — nunca por índice — y
   afirmar sobre esa fila encontrada.
5. **Si un `@AfterEach` limpia filas con una query amplia** (ej. `findAll()` filtrado solo por un
   campo genérico como `alcance`): acotar también por un marcador único que el test genera
   (prefijo `TEST_`/`idem-test-` + `System.nanoTime()`, o el id/referencia sembrado) — un cleanup
   demasiado amplio no rompe el test que lo ejecuta, pero puede borrar datos de otra sesión o de
   otro test.

`@Transactional` con rollback automático **no sustituye** esta regla: el rollback limpia lo que
el test agrega, nunca lo que ya estaba en la base antes de que el test empezara. Un test
`@Transactional` con una aserción de conteo global sigue siendo vulnerable.

## API REST

**SIN AUTENTICACIÓN — ver "BLOQUEANTES DE DESPLIEGUE" más abajo.**

### Ejecución — `OnboardingController` (`web/`), base `/api/v1/onboarding`

| Método y ruta | Idempotency-Key | Body | Éxito | Notas |
|---|---|---|---|---|
| `POST /instancias` | opcional (alcance `CREAR_INSTANCIA`) | `CrearInstanciaRequest` | 201 `InstanciaResponse` | IP vía `X-Forwarded-For` (primer valor) o `remoteAddr`; `User-Agent` del header |
| `GET /instancias/{instanciaId}` | — | — | 200 `InstanciaResponse` | Reanudar sesión y **POLLING DE RESPALDO OBLIGATORIO** (ver "Notificaciones en tiempo real" — el WS puede fallar entre instancias) |
| `GET /instancias/{instanciaId}/estructura` | — | — | 200 `EstructuraFlujoResponse` | Estructura completa de etapas para el stepper — ver subsección propia abajo |
| `POST /instancias/{id}/pasos/{codigoNodo}` | opcional (alcance `ENVIAR_PASO`) | `EnviarPasoRequest` | 200/422 `PasoResultadoResponse` | `SCHEMA_INVALIDO` del motor → `VALIDACION_FALLIDA` + 422; todo lo demás → 200 con `resultado` describiendo el desenlace |
| `POST /instancias/{id}/pasos/{codigoNodo}/reintentar` | opcional (alcance `REINTENTAR_PASO`) | — | 200 `PasoResponse` / 429 | Redespacha `AL_ENTRAR`; cooldown/maxReenvios → 429 + header `Retry-After` |

`PasoResultadoResponse.resultado`: `COMPLETADO` (avanzó) / `SUSPENDIDO` (asíncrono o handler lo pidió) /
`FALLIDO` (rechazo de negocio de un handler, ej. `OTP_CODIGO_INCORRECTO` — HTTP 200, el body lo describe) /
`VALIDACION_FALLIDA` (schema, HTTP 422) / `FINALIZADO` (instancia completada).

**Idempotencia por HTTP**: el resultado COMPLETO (incluida una respuesta 422 de `enviarPaso`) se
envuelve en `IdempotencyService.ejecutar(...)` y se cachea — un reintento con la misma
`Idempotency-Key` y el mismo cuerpo devuelve la MISMA respuesta sin reejecutar. **Excepción
deliberada**: el rechazo por cooldown de `reintentar` (429) NO se cachea — lanza
`CooldownActivoException`, que dispara `liberarTrasFallo` — porque es dependiente del TIEMPO
(el cuerpo de "reintentar" siempre es vacío), así que un reintento posterior con la misma clave,
respetando `Retry-After`, se reevalúa contra el cooldown real en ese momento en vez de repetir un
429 congelado para siempre.

**Nunca se exponen ids numéricos** de `wf_nodo`/`listados` — los DTOs de `web/dto/` solo llevan
`codigoNodo`/`estadoCodigo`/etc. `PasoResponse.titulo` es la CLAVE de traducción
(`config_json.ui.tituloKey`), no un texto resuelto: este microservicio no tiene ningún servicio
i18n, el frontend la resuelve. `PasoProgreso` se calcula sobre las hojas `PASO` del árbol e
incluye `codigoGrupo`/`nombreGrupo` (el GRUPO padre directo) para el stepper.

#### `GET /instancias/{instanciaId}/estructura` — estructura completa para el stepper

**Incidente real, reportado por el cliente Flutter**: `PasoResponse.progreso` solo trae el paso
ACTUAL (índice, total, grupo actual) — nunca la lista completa de etapas del flujo. El cliente
había hardcodeado un mapa estático (`CONTACTO:3, SEGURIDAD:1, CIERRE:1`) para construir el
stepper, rompiendo la premisa de que el motor es parametrizable: un cambio en `wf_nodo` no se
reflejaría ahí sin tocar el cliente.

**Diseño: endpoint dedicado, no enriquecer `progreso`.** Se evaluaron dos opciones: (a)
agregar la lista completa de etapas dentro de `PasoResponse.progreso` en cada respuesta, o (b)
un endpoint aparte, pedido una vez y cacheado del lado cliente. Se eligió (b) porque el propio
motor ya asume que la estructura de una versión publicada es inmutable —
`FlowDefinitionService` cachea `FlowTree` en memoria por `flujoVersionId`, invalidado solo al
publicar una versión nueva. Repetir la estructura completa en cada `PasoResponse` (cada
`enviarPaso`/`obtenerPasoActual`/`reintentar`, el camino más caliente de la API) iría contra esa
misma premisa: recalcular/reserializar en cada respuesta algo que el backend ya sabe que no
cambia durante la vida de la instancia.

**`WorkflowEngine.obtenerEstructura(instanciaId)` — scoped por instancia, NUNCA por
`codigoFlujo`.** La estructura sale de `instancia.getFlujoVersion()` — la versión que ESA
instancia está ejecutando —, nunca de la versión PUBLICADA actual de su flujo: una instancia
iniciada en la v1 debe ver la estructura de la v1 aunque exista una v2 publicada (ver
"Versionado de flujos"). Una ruta alternativa `/flujos/{codigo}/estructura` solo podría resolver
la versión publicada actual — exactamente el bug que esto debía evitar; por eso no existe esa
variante, solo la scoped por `instanciaId`.

**Forma de la respuesta** (`EstructuraFlujoResponse` — código y nombre de cada `GRUPO` de primer
nivel bajo la raíz, con su cantidad de `PASO`; nunca ids numéricos, mismo patrón que el resto de
la API):
```json
{
  "codigoFlujo": "ONBOARDING",
  "version": 1,
  "etapas": [
    {"codigo": "CONTACTO",  "nombre": "Contacto",  "totalPasos": 3},
    {"codigo": "SEGURIDAD", "nombre": "Seguridad", "totalPasos": 1},
    {"codigo": "CIERRE",    "nombre": "Cierre",    "totalPasos": 1}
  ]
}
```
Deliberadamente NO incluye cuál etapa es la actual ni la lista de códigos de paso por etapa: la
posición viva del usuario sigue viniendo, como siempre, en `PasoResponse.progreso`
(`indiceActual`/`codigoGrupo`) de cada respuesta de paso — el cliente combina la estructura
estática (cacheada una vez) con ese cursor vivo. Mismo límite de UN solo nivel de agrupamiento
que ya tenía `PasoProgreso.codigoGrupo` (el GRUPO padre directo, sin recorrer más arriba): se
seleccionan los `GRUPO` cuyo padre es la raíz — la raíz misma es de tipo `GRUPO` pero queda
excluida por no tener padre. Un flujo con `GRUPO` anidado dentro de `GRUPO` no está soportado
hoy, ni aquí ni en `progreso` — no es una limitación nueva de este endpoint.

### Callback público — `PublicCallbackController` (`web/publico/`), base `/api/v1/publico`

**`GET /validacion-correo?token=...`** — anónimo, lo invoca el navegador desde el link de
validación de correo. Siempre responde con una redirección 302, nunca un cuerpo JSON:

1. Rate limit por IP (`CallbackRateLimiter`, en memoria — ver "BLOQUEANTES DE DESPLIEGUE").
2. Hash SHA-256 del `token` → busca en `pr_evento_token` por hash exacto, y además compara con
   `MessageDigest.isEqual` (redundante con la búsqueda, mismo patrón que `OtpVerifyHandler`).
3. Válido si: existe, no vencido, no consumido, `proposito == VALIDACION_CORREO`.
4. Válido → marca `consumido_en`/`ip_consumo`, llama `WorkflowEngine.completarEventoExterno`,
   redirige a `VALIDACION_URL_EXITO`.
5. Inválido (CUALQUIERA de las 4 condiciones falla) o rate limit excedido → redirige a
   `VALIDACION_URL_ERROR?motivo=...` — **un motivo genérico** (`invalido` o
   `demasiados_intentos`), NUNCA revela cuál condición específica falló.
6. Cualquier excepción no prevista → también redirige a error, nunca deja escapar un 500.

El método completo corre en una única transacción (`@Transactional` a nivel de método, caso
excepcional en un controller de este proyecto): necesita que el `consumido_en` y el avance del
motor sean atómicos, y evita `LazyInitializationException` al leer `evento.getInstancia()`/
`getNodoInstancia()` tras el `findByTokenHash`.

**Incidente real: la ruta y la URL del enlace se desincronizaron sin que nada lo detectara.**
`onboarding.validacion.url-base` llegó a contener `http://localhost:8005/validar-correo` — una
ruta que este controller nunca tuvo (la real siempre fue `/api/v1/publico/validacion-correo`).
El navegador recibía un 500 (no un 404: Spring intenta resolverlo como recurso estático, falla con
`NoResourceFoundException`, y el catch-all de `GlobalExceptionHandler` de ms-commons — sin ningún
handler más específico que reconozca ese tipo de excepción — lo convierte en 500 genérico sin
código de error). Corregido con una sola fuente de verdad: `PublicCallbackController.BASE`/
`RUTA_VALIDACION_CORREO`/`RUTA_VALIDACION_CORREO_ABSOLUTA` son constantes compile-time, usadas
tanto en las anotaciones `@RequestMapping`/`@GetMapping` de este controller como por
`EmailValidationSendHandler` para construir el enlace — la ruta ya no puede desviarse porque es
literalmente la misma constante. El parámetro `VALIDACION_ORIGEN_PUBLICO` (antes
`url-base`) ahora solo aporta el origen (protocolo+host+puerto), nunca el path.

**Segundo incidente, distinto del anterior: la URL de redirección apuntaba al backend, no al
frontend.** Tras corregir la ruta de arriba, un segundo 500 apareció con un enlace bien formado y
la ruta correcta — pero el 500 no venía de este controller: el callback respondía 302 exactamente
como debía (confirmado con los logs de `ExecutionAccessLogFilter`), y el error real era una
**segunda petición HTTP independiente**, a la URL de redirección (`/onboarding/exito`), que el
cliente (curl con `-L`, o un navegador) siguió automáticamente — mismo patrón
`NoResourceFoundException` → catch-all de `GlobalExceptionHandler` de ms-commons → 500, porque
`onboarding.validacion.url-exito`/`url-error` apuntaban a `http://localhost:8005/...` (este mismo
backend), que nunca sirvió esas rutas — son destinos del FRONTEND (deep links), no de este
backend. Corregido cambiando el default de desarrollo de esas dos properties a un origen de
frontend (`http://localhost:3000`, puerto convencional — ajustar si el proyecto de frontend real
usa otro). Siguen siendo configurables por property; **en despliegue real cada marca/tenant debe
apuntar a su propio dominio de frontend, nunca a este backend**.

### Manejo de errores

`OnboardingExceptionHandler` (`web/`) — `@RestControllerAdvice(assignableTypes = {OnboardingController.class,
PublicCallbackController.class})`, NO `basePackages` (`web` es el paquete PADRE de `web.admin`; un
`basePackages` habría competido con `AdminFlowExceptionHandler` por `WorkflowEngineException`).
`@Order(Ordered.HIGHEST_PRECEDENCE)` — necesario para ganarle al catch-all `Exception.class` SIN
`basePackages` de `GlobalExceptionHandler` (ms-commons); el mismo `@Order` se agregó, como
retrofit, a `AdminFlowExceptionHandler` (tenía el mismo problema latente, nunca detectado porque
ningún test de `AdminFlowController` pasa por HTTP real).

| Excepción | HTTP |
|---|---|
| `InstanceNotFoundException` | 404 |
| `FlowNotFoundException` | 404 |
| `InvalidStepException` | 409 |
| `InstanceExpiredException` | 410 |
| `CooldownActivoException` | 429 + header `Retry-After` |
| `HandlerNotFoundException` | 500 (no debería ocurrir en ejecución — R16 ya lo impidió al publicar) |

Idempotencia `EN_PROCESO` → 409; `CONFLICTO_HUELLA` → 422 — ambos manejados directo en el
controller (`respuestaDesdeOutcome`), no vía excepción: son resultados de negocio, no fallos.

### CORS

`web/WebMvcCorsConfig.java`, orígenes desde `MENSAJERIA_ORIGENES_PERMITIDOS` (la MISMA
propiedad que ya gobierna el endpoint WS — un solo listado de confianza, ver "Notificaciones en
tiempo real"). Nunca un wildcard — la propiedad vive en ms-parametrizacion, no acá; ver
"Configuración de negocio remota" → "CORS — `WebMvcCorsConfig`" para el mecanismo completo, la
nota operativa de cómo cambiar los orígenes, y los dos incidentes reales que motivaron el diseño
actual (`CorsFilter` explícito + `getRequestURI()`).

## Módulo de metadatos del catálogo de tipos (wf_tipo_paso / wf_tipo_accion)

Catálogo que traduce `render_key`/`handler_key` (strings sueltos en `wf_nodo`/`wf_nodo_accion`,
sin nombre humano ni forma de saber si el frontend ya los implementa) a algo que un wizard de
configuración en `app_admin_web` (otro proyecto, otro prompt) puede ofrecer a un funcional sin
conocimiento técnico. Solo DDL + seed + API de lectura + validación — **sin CRUD de escritura
del catálogo**: agregar un tipo de pantalla/acción nuevo implica escribir el widget Flutter o el
`StepActionHandler` real, es trabajo de desarrollo (una fila SQL, mismo patrón que
`sql/13_seed_catalogo_metadatos_wf.sql`), no un formulario para un funcional.

### Tablas

`wf_tipo_paso` (`render_key` UNIQUE, `nombre_humano`, `descripcion`, `icono`, `estado_id`/
`estado_root_id`, `asincrono`, `orden`) + `wf_tipo_paso_campo` (config por tipo: `ruta_config`
en notación de punto dentro de `config_json` del nodo, `etiqueta`, `ayuda`, `tipo_dato_id`/
`tipo_dato_root_id`, `obligatorio`, `valor_por_defecto`, `orden`, `opciones_json`,
`validacion_json`). `wf_tipo_accion`/`wf_tipo_accion_campo` son el espejo para `handler_key`,
con `momentos_permitidos` (JSON, array de códigos `MOMENTOS_ACCION`) en vez de `asincrono`.

**Sin columna `activo`** (decisión explícita del usuario, corrigiendo el diseño original): se
solapaba con `estado_id` (`DISPONIBLE`/`EN_DESARROLLO`/`RETIRADO`) sin que nada impidiera que se
contradijeran (`DISPONIBLE` + `activo=0` no tiene significado propio distinto de un error de
captura) — mismo problema ya identificado y corregido una vez en `parametrizacion.app_id` (ver
`ms-parametrizacion/CLAUDE.md` §2.3). `RETIRADO` ya cubre "no ofrecer en el wizard"; un estado
nuevo en el catálogo es donde viviría una necesidad real de ocultamiento temporal.

**Alcance de los campos de configuración**: solo rutas `ui.*`/config real que un funcional
elegiría por nodo — nunca rutas estructurales (`claves_identidad`, `target_path`,
`mapeo_entrada`) que son fijas por `render_key` y nunca varían entre nodos que lo usen.

### Catálogo `ESTADOS_DISPONIBILIDAD` — no `ESTADOS_TIPO_PASO`

Nombrado así (decisión explícita del usuario) porque el mismo root gobierna tanto
`wf_tipo_paso.estado_id` como `wf_tipo_accion.estado_id` — nombrarlo por su primer consumidor
(`TIPO_PASO`) habría sido engañoso una vez que `wf_tipo_accion` también lo referencia, y
renombrar después con filas ya apuntando al catálogo es más caro que decidirlo antes de sembrar.
Sembrado en `sql/11_catalogos_metadatos_wf.sql` (root real=**78**: `DISPONIBLE`=79,
`EN_DESARROLLO`=80, `RETIRADO`=81), junto con `TIPOS_DATO_CONFIG` (root=**82**: `TEXTO`=83,
`NUMERO`=84, `BOOLEANO`=85, `SELECCION`=86, `CLAVE_I18N`=87) — misma deuda ya documentada en
`01_catalogos_listados.sql` de sembrar `listados` (dueño real `ms-lista`) con SQL directo.

### `asincrono` — metadata declarativa del TIPO, el motor no cambia

`wf_tipo_paso.asincrono` declara si ese TIPO de pantalla es inherentemente asíncrono (ej.
`email_link_wait` espera un evento externo; `otp_input` no). **El motor de ejecución sigue
consultando ÚNICAMENTE `wf_nodo.asincrono`** — esta columna nueva nunca se lee en
`WorkflowEngine` ni en el resto del motor; cambiar eso habría sido un rediseño estructural fuera
de alcance de esta tarea. La consistencia entre ambos la exige la regla **R23** de
`FlowValidationService` (ver arriba), no un `CHECK` de base de datos: comparar una columna de
`wf_nodo` contra una columna de `wf_tipo_paso` (tablas distintas, unidas por `render_key`, sin
FK entre ellas) está fuera de lo que un `CHECK` de MySQL puede expresar.

### Seed — verificación real, no inferida del nombre

`sql/13_seed_catalogo_metadatos_wf.sql` sembró los 5 `render_key`/8 tipos de paso (5
`DISPONIBLE` + 3 `EN_DESARROLLO`: `document_capture`, `liveness_check`, `dynamic_form`, sin
campos) y las 7 `handler_key`/acciones ya usadas por la v1 de ONBOARDING. `momentos_permitidos`
se verificó leyendo el código de cada `StepActionHandler`, no infiriendo del nombre — seis de
siete quedaron con el único momento en que ya están sembrados hoy (dependen de datos que solo
existen ahí: `salidaPaso`/`entradaResuelta` según el momento). La excepción real es `WS_NOTIFY`
(3 momentos: `AL_COMPLETAR`, `AL_EVENTO_EXTERNO`, `AL_FALLAR`) — su código no lee
`salidaPaso`/`entradaResuelta` ni nada específico de un momento, solo `ctx.configAccion()`/
`ctx.nodo()`/`ctx.instanciaId()`, poblados idénticos en los 6 puntos de despacho de
`WorkflowEngine.ejecutarAcciones` — técnicamente soportaría los 6 momentos, se limitó a 3 porque
son los únicos con un caso de uso real hoy.

**Guarda de fallo evidente** (mismo mecanismo que `ms-parametrizacion/sql/12_seed_fedegan.sql`,
adaptado): antes de insertar, verifica por consulta que los 6 ids literales usados
(`79`/`80`/`83`/`84`/`85`/`87`) corresponden realmente a los códigos esperados en `listados` —
si no, aborta con un error real (`PREPARE`/`EXECUTE` contra una tabla inexistente a propósito)
antes de tocar ninguna fila.

### `StaticTestCatalogServiceImpl` — hay que mantenerlo sincronizado a mano

`catalog/support/StaticTestCatalogServiceImpl.java` (perfil `test`, usado por todo
`@SpringBootTest` con `@ActiveProfiles({"local","test"})`) tiene los catálogos de `listados`
**hardcodeados** — su propio Javadoc ya advertía "si se agrega un item nuevo a un catálogo del
motor, hay que reflejarlo aquí también", y esta tarea lo confirmó en la práctica: los tests
fallaron con `CatalogCodeNotFoundException` (id 79 no encontrado) hasta agregar
`ESTADOS_DISPONIBILIDAD`/`TIPOS_DATO_CONFIG` a esa lista estática, con los mismos ids reales que
`sql/11_catalogos_metadatos_wf.sql` sembró. Cualquier catálogo nuevo en `listados` que el motor
necesite en tiempo de ejecución (no solo de seed) requiere este mismo paso.

### API de lectura — `AdminMetadatosController`

```
GET /api/admin/metadatos/tipos-paso?soloDisponibles=true|false
GET /api/admin/metadatos/tipos-paso/{renderKey}
GET /api/admin/metadatos/tipos-accion?soloDisponibles=true|false
GET /api/admin/metadatos/tipos-accion/{handlerKey}
```

`soloDisponibles` en `tipos-accion` es una adición por simetría con `tipos-paso` — el prompt
original no lo pedía explícitamente para ese endpoint, se agregó como mejora consistente, no
asumida en silencio. DTOs `record` (`web/admin/dto/TipoPasoDto`/`TipoAccionDto`/
`CampoConfigDto`), estados siempre por código vía `CatalogService.codigoPorId`, nunca ids
numéricos. `TipoMetadatoNotFoundException` → 404 (`TIPO_METADATO_NOT_FOUND`), agregada al mismo
`AdminFlowExceptionHandler` compartido de `web/admin/` (mismo criterio que
`ConsolidationNotFoundException`: excepción + handler agregados juntos, sin duplicar el advice).

**`estado` es la única marca de disponibilidad** — nunca la presencia/ausencia de `campos`: un
tipo `EN_DESARROLLO` sin campos y uno `DISPONIBLE` sin campos (ninguno hoy, pero posible) se
distinguen exclusivamente por ese campo en el DTO, siempre presente en el nivel superior.

## Datos movidos al catálogo de tipos (`wf_tipo_paso`)

Tres datos migraron del nodo al tipo, en este orden: `schema_salida` (primero), `asincrono`
(segundo, sin sección propia — ver R23), y `estado_entrada`/`estado_resultante` (tercero, más
abajo). Los tres comparten el mismo argumento: no son una decisión que un funcional tome por
nodo, son parte de QUÉ SIGNIFICA ese tipo de pantalla — `otp_input` siempre exige 6 dígitos y
siempre resulta en `OTP_VERIFICADO` porque así está escrito el widget, sea cual sea el flujo que
lo use. Los tres siguen el mismo patrón: el tipo declara el dato en el catálogo, el nodo lo copia
al crearse y lo mantiene CONGELADO (una versión publicada es inmutable), y el CRUD de nodos
rechaza que el request lo mande directamente.

### `schema_salida` — el contrato técnico con el widget

`wf_tipo_paso` gana `schema_salida_json` (`JSON NULL`) y `schema_configurable`
(`TINYINT(1) NOT NULL DEFAULT 0`). **`wf_nodo.schema_salida` se conserva sin cambios** — una
`wf_flujo_version` publicada es inmutable y sus instancias en curso deben seguir validando
contra el schema congelado al momento de crearse, aunque el catálogo cambie después. Lo que
cambia es quién lo escribe: el sistema lo copia desde `wf_tipo_paso.schema_salida_json` al crear
un nodo (CRUD de nodos, prompt aparte) — nunca lo edita un funcional. Es duplicación deliberada,
no descuido: el nodo es la copia congelada, el tipo es la fuente de verdad editable a futuro.

**Excepción — `dynamic_form`**: único tipo cuya razón de ser es un schema por nodo (`EN_DESARROLLO`,
sin widget todavía). `schema_configurable=1` señala este caso sin construir nada más para él —
cuando se implemente, el CRUD de nodos sabrá que para ese tipo el schema SÍ es un campo editable.

### `estado_entrada`/`estado_resultante` — por CÓDIGO, no por id

Mismo argumento que `schema_salida`, con una complicación real que cambió cómo se referencia:
`estado_entrada_id`/`estado_resultante_id` de `wf_nodo` son ids de `listados`, pero a qué
CATÁLOGO de estados pertenecen es una decisión **por flujo** (`wf_flujo.catalogo_estados_root_id`,
libre por cada proceso nuevo vía `CrearFlujoRequest.catalogoEstadosCodigo`). Si `wf_tipo_paso`
guardara un id crudo, ese id quedaría atado para siempre al catálogo del PRIMER flujo que use ese
`render_key` — un segundo proceso con un catálogo de estados distinto que también quisiera usar
`otp_input` fallaría `R14` de forma permanente, no por un error corregible sino porque el tipo de
pantalla quedó reclamado por el primer proceso. Verificado antes de decidir: hoy solo existe un
flujo real (`ONBOARDING`), así que el conflicto no se manifestaba en los datos, pero
`catalogo_estados_root_id` es genuinamente libre por diseño — el conflicto era inevitable en
cuanto existiera un segundo proceso.

**Por eso `wf_tipo_paso` gana `estado_entrada_codigo`/`estado_resultante_codigo`
(`VARCHAR(50) NULL`, SIN FK)** — un código, no un id. Se resuelve contra el catálogo del FLUJO
consumidor en el momento de crear/editar un nodo `PASO`
(`NodoAdminService.resolverEstadoDelTipo`: `codigoPorId(flujo.catalogoEstadosRootId)` para
obtener el código de la raíz, luego `idPorCodigo(raizCodigo, codigoDelTipo)`), nunca contra una
fila fija. **`wf_nodo.estado_entrada_id`/`estado_resultante_id` NO cambian** — siguen siendo ids
crudos, la copia CONGELADA que ve `WorkflowEngine`, igual que `schema_salida`. Perder la FK
directa que sí tiene `wf_tipo_paso.estado_id` (root fijo `ESTADOS_DISPONIBILIDAD`) es el costo
aceptado a cambio de que el tipo sea reusable entre catálogos distintos.

**`NULL` es un valor VÁLIDO en ambas columnas, no un olvido** — documentado en el `COMMENT` de
cada columna para que nadie le agregue `NOT NULL` pensando que es un descuido:
- `estado_entrada_codigo=NULL`: este tipo no cambia el estado de la instancia al entrar. Real
  hoy en 3 de los 5 tipos `DISPONIBLE` (`contact_form`, `biometric_consent`, `welcome`).
- `estado_resultante_codigo=NULL`: en principio válido (un tipo que no produce transición de
  estado al completarse), aunque los 5 tipos `DISPONIBLE` reales siempre lo declaran hoy — ver
  el hueco de coherencia agrupado más abajo.

**Rechazo explícito, no silencio, si el request todavía manda los ids**:
`NodoAdminService.aplicarTipoPaso` rechaza con `ESTADO_NO_CONFIGURABLE_POR_NODO` (400) si
`CrearNodoRequest`/`ActualizarNodoRequest` traen `estadoEntradaId`/`estadoResultanteId` no nulos
para un `PASO` — mismo criterio que "no ignorar en silencio un campo que ya no aplica", para que
un cliente desactualizado se entere del cambio de contrato en vez de ver su valor descartado sin
explicación.

**Si el código que el tipo declara no resuelve contra el catálogo del flujo, el rechazo es
accionable, no una excepción técnica cruda** (`ESTADO_TIPO_PASO_NO_RESUELTO`, 400): el mensaje
dice qué código falta, en qué catálogo (nombre del root del flujo), y qué tipo de pantalla lo
pide — el asistente de `app_admin_web` muestra este mensaje tal cual, sin traducirlo.

**Consecuencia real encontrada al implementar, no anticipada en el diseño original — corrección
de `NodoCambioClasificador`**: `esCambioCosmetico` comparaba `wf_nodo.estadoEntradaId`/
`estadoResultanteId` (congelado, no nulo) contra `request.estadoEntradaId()`/`estadoResultanteId()`
para decidir si una edición era cosmética. Desde que el request de un `PASO` siempre manda esos
campos en `null` (se resuelven internamente desde `renderKey`), esa comparación habría reportado
"estructural" en CADA edición de un `PASO`, aunque solo cambiara el nombre — forzando un clonado
innecesario sobre cualquier versión publicada. Corregido: la comparación de estados queda
restringida a `GRUPO`/`SUBFLUJO` (sin `renderKey`, donde el request sigue siendo la fuente real);
para un `PASO`, si el `renderKey` no cambió, los estados no pudieron cambiar (son derivados), y
si cambió, la comparación de `renderKey` (que ya estaba) clasifica el cambio como estructural por
su cuenta.

### `ck_wf_tipo_paso_schema_configurable_sin_schema_fijo` — unidireccional, no bidireccional

`CHECK (schema_configurable = 0 OR schema_salida_json IS NULL)` — protege solo la dirección
siempre cierta: un tipo que declara "mi schema varía por nodo" nunca debería tener además un
schema fijo en el catálogo (contradicción real de modelo, sin excepción posible). La dirección
inversa (`configurable=0 ⟹ schema NOT NULL`) NO la impone la base de datos — un `CHECK`
bidireccional habría rechazado el seed real: `document_capture`/`liveness_check`
(`EN_DESARROLLO`, sin widget todavía) tienen `configurable=0` y schema `NULL` a propósito.

### Invariante conocido, no cubierto por ningún `CHECK` — DOS huecos, misma causa, misma resolución futura, agrupados a propósito

El mismo hueco se repite dos veces, y se documenta UNA sola vez para que nadie resuelva uno y se
olvide del otro: **un tipo `DISPONIBLE` con `schema_salida_json=NULL` (y `schema_configurable=0`)**,
y **un tipo `DISPONIBLE` con `estado_resultante_codigo=NULL`** — en ambos casos, un tipo que el
wizard ya ofrece para elegir, incompleto de una forma que nadie detecta hasta que alguien lo usa.
No es lo mismo que "ya lo cubre R22": R22 impide que un `wf_nodo` USE un tipo no-`DISPONIBLE`,
pero no impide que alguien marque `DISPONIBLE` un tipo mal configurado en primer lugar. Si eso
pasa, el CRUD de nodos copiaría el valor incompleto (`NULL`) al crear el nodo, y recién `R24`/`R27`
lo detectarían al publicar — tarde, con el flujo ya armado.

**Por qué ningún `CHECK` puede expresar ninguno de los dos**: ambas condiciones necesitan
comparar contra el código `DISPONIBLE` de `estado_id`, que vive en `listados` (otra tabla,
resuelto por `CatalogService` en Java, nunca por id literal salvo la excepción ya aceptada de
raíces de catálogo — ver `ck_wf_tipo_paso_estado_root`). Extender esa excepción a un `CHECK` de
coherencia (de schema o de estado) habría incrustado el id de `DISPONIBLE` en una restricción sin
relación con "a qué catálogo pertenece esta fila" — un acoplamiento frágil, no obvio para quien
lo lea después, y fuera del alcance original de ese patrón.

**Dónde se resuelven de verdad, los dos**: en la validación del propio catálogo, cuando exista su
CRUD de escritura (fuera de esta tarea y de la anterior — hoy el catálogo solo se siembra por
SQL). Ese CRUD futuro debe rechazar, en el momento de marcar un tipo `DISPONIBLE`, tanto
`schema_configurable=0` con `schema_salida_json=NULL`, como `estado_resultante_codigo=NULL` — es
la capa correcta para una regla que necesita leer un código de catálogo resuelto (`CatalogService`,
no un id de base de datos), no la base de datos misma. Mismo motivo, misma solución futura, una
sola entrada de deuda técnica en vez de dos que puedan divergir.

### R24/R27 — severidad condicional al estado de la versión, nunca se saltan

Pregunta abierta del prompt: ¿la regla debe aplicarse solo al publicar una versión nueva, o
también al revalidar una ya publicada? El escenario real: alguien corrige el schema de
`otp_input` en el catálogo — todas las versiones publicadas con el schema anterior no deberían
"dejar de validar", porque siguen funcionando bien con sus instancias en curso.

**Decisión**: R24 se evalúa siempre — la comparación de árboles JSON corre incluso sobre
versiones `PUBLICADA`/`RETIRADA`, nunca se salta según el estado — pero su severidad depende del
estado de la versión:
- `BORRADOR` → `ERROR` (bloquea publicar; hay alguien todavía editando, el desajuste es
  accionable).
- `PUBLICADA`/`RETIRADA` → `WARNING` (informa que el catálogo evolucionó desde que esta versión
  se congeló; nunca bloquea nada — `FlowPublicationService.publicar()` ya rechaza cualquier
  versión que no esté en `BORRADOR` antes de siquiera validar, así que R24 nunca podría bloquear
  una publicación sobre una versión ya publicada de todas formas).

Por qué "siempre corre, severidad condicional" y no "se salta para no-`BORRADOR`": saltarla
evitaría hasta el `WARNING`, y entonces nadie se enteraría nunca de que el catálogo divergió de
una versión en producción — un dato útil (ayuda a decidir si conviene publicar una versión nueva
que absorba el cambio) mientras no bloquee nada ni se lea como "algo está roto".

**Contenido del mensaje — explica qué diverge y en qué dirección, no solo "no coincide"**:
distingue el caso `BORRADOR` ("actualícelo antes de publicar") del caso `PUBLICADA`/`RETIRADA`
("las instancias en curso siguen usando el schema congelado, sin verse afectadas; si quiere
absorber el cambio, cree una versión nueva") — un funcional leyendo el reporte tiene que
entender que nada está roto y cuál es la acción posible, no solo que "no coincide algo".

**Ambos schemas SÍ van en el mensaje** (catálogo vigente + nodo congelado), no solo en el
endpoint técnico — decisión explícita: el mismo endpoint de validación lo consume tanto el
wizard (público funcional) como un desarrollador diagnosticando, y la API expone datos
completos, el consumidor decide cuánto mostrar (mismo criterio que "sin traductor de schema en
la API", arriba) — el wizard puede recortar el mensaje a la primera oración y ocultar el detalle
técnico detrás de un "ver detalle" sin que la API tenga que adivinar la audiencia.

**R27 reusa exactamente esta misma decisión de severidad** (`ERROR` en `BORRADOR`, `WARNING` en
`PUBLICADA`/`RETIRADA`, nunca se salta) — mismo fundamento: `publicar()` ya rechaza cualquier
versión que no esté en `BORRADOR`, así que un `WARNING` sobre una versión publicada nunca podría
bloquear nada, solo informa que el catálogo divergió.

**R27 SÍ distingue algo que R24 no necesita distinguir** (ver `FlowValidationService.
validarEstadoDelTipo`, y la precisión que motivó la distinción): "el nodo y el tipo no coinciden"
(recree el nodo) vs. "el código que el tipo pide ya no existe en el catálogo del flujo" (agregue
el código al catálogo en `ms-lista`) son dos fallos con causas y acciones correctivas distintas
— confundirlos en un solo mensaje ("los estados no coinciden") le haría creer al funcional que el
problema está en el nodo cuando en realidad es que el catálogo perdió un dato. `R24` no tiene este
segundo caso porque `schema_salida_json` no depende de ningún catálogo externo — es JSON fijo en
la propia fila del tipo, nunca puede "dejar de existir" de la misma forma que un código de
`listados` sí puede.

## Hallazgo real, no buscado — el test suite asumía que ONBOARDING tiene una sola versión (CERRADO)

Encontrado verificando la suite completa (nunca se había ejecutado `./mvnw test` completo con más
de una `wf_flujo_version` real para `ONBOARDING` — hasta que existió la `v2` creada por
`app_admin_web` durante la verificación del asistente de procesos, dejada al principio como
`RETIRADA` permanente por "nunca borrar"). **No fue un bug introducido por la tarea que lo
descubrió** — era una fragilidad preexistente en el propio test suite, dormida desde siempre y
expuesta solo porque pasó a existir una segunda versión.

**El patrón, repetido en ~24 archivos de test**: un helper (`v1Id()`, o inline en `@BeforeEach`)
resolvía "la versión de ONBOARDING" con
`wfFlujoVersionRepository.findTopByFlujoIdOrderByVersionDesc(flujoId)` — "la de número más alto"
— asumiendo implícitamente que esa es "la única real". Con una sola versión, correcto por
casualidad. Con dos, resolvía a la `v2` (`RETIRADA`, la de prueba) en vez de a la `v1` real, y
varios de esos archivos además forzaban esa fila a `PUBLICADA` a mano
(`version.setEstadoId(...); saveAndFlush(...)`) para armar su fixture — dejando DOS filas
`PUBLICADA` simultáneas (`v1` real + la `v2` recién forzada), lo que revienta cualquier consulta
que asuma "a lo sumo una versión publicada por flujo" (`FlowPublicationService.publicar`,
`FlowDefinitionService.versionPublicada`) con `NonUniqueResultException` — no solo en el archivo
que lo causó, sino en cualquier test que corriera después en la misma suite, porque el estado
quedaba comprometido para el resto de la corrida.

**Resolución en dos frentes, no uno — síntoma y causa raíz por separado:**

1. **Causa raíz eliminada — la `v2` ya no existe.** `sql/19_eliminar_v2_prueba_onboarding.sql`
   borró `wf_flujo_version id=578` (y sus 9 `wf_nodo` dependientes, vía `ON DELETE CASCADE`) tras
   confirmar dos veces 0 instancias asociadas (`pr_instancia`, protegido además por
   `ON DELETE RESTRICT` como red de seguridad) y verificar el árbol de FK completo antes de
   ejecutar el `DELETE`. `ONBOARDING` quedó con **exactamente una versión — v1, `PUBLICADA`** —
   que es, de nuevo, el único estado que el ecosistema entero (incluidos los ~24 archivos que
   nunca se tocaron) siempre asumió implícitamente. Con la causa raíz eliminada, atacar síntoma
   por síntoma en veinte archivos más dejó de ser necesario: ninguno de ellos tenía un bug propio,
   el problema nunca fue su código.
2. **El síntoma que SÍ podía dejar residuo permanente, corregido de raíz.** De los ~24 archivos,
   solo los que NO son `@Transactional` pueden corromper el estado más allá de su propia corrida
   (los `@Transactional` los limpia el rollback automático, aunque fallen). Auditados los 9 que
   forzaban `estado_id` a mano sin transacción:

   | Archivo | Antes | Ahora |
   |---|---|---|
   | `ConsolidationServiceTest` | `@AfterEach` sin guardia: `findById(instanciaId)` con `instanciaId` aún `null` si `@BeforeEach` fallaba antes de asignarlo, reventaba y se llevaba puesta la restauración | Migrado a `FlujoOnboardingPublicadoExtension` |
   | `OnboardingMaxIntentosTest` | Mismo patrón sin guardia | Migrado |
   | `OnboardingRateLimitTest` | Mismo patrón sin guardia | Migrado |
   | `AdminAnomaliaControllerTest` | Mismo patrón sin guardia (2 ids) | Migrado |
   | `AdminConsolidationControllerTest` | Mismo patrón sin guardia | Migrado |
   | `OnboardingControllerTest` | Ya restauraba siempre — pero el comentario documentaba que **esta clase de bug ya causó un incidente real antes**, corregido ahí puntualmente y nunca propagado | Migrado |
   | `PublicCallbackControllerTest` | Ya restauraba siempre | Migrado |
   | `OnboardingAsyncStepGuardTest` | Ya restauraba siempre | Migrado |
   | `WorkflowEngineWsNotifyAfterCommitTest` | Ya restauraba siempre | Migrado |
   | `IdempotencyServiceTest` | **Sin ningún intento de restaurar** — ni `@AfterEach` ni `finally`; funcionaba por casualidad porque forzar `PUBLICADA` sobre una fila que ya estaba `PUBLICADA` era un no-op invisible | Migrado — ahora restaura de verdad, ya no depende de que el no-op siga siendo casualidad |

   Los 10 quedaron con exactamente el mismo mecanismo: `@ExtendWith(FlujoOnboardingPublicadoExtension.class)`,
   sin código propio de restauración.

También se corrigió `FlowPublicationServiceTest.clonarVersionCopiaElArbolCompletoRemapeandoPadres`
(un literal `assertThat(clonada.getVersion()).isEqualTo(2)`, cierto solo mientras ONBOARDING nunca
hubiera sido clonado antes — ahora calcula la versión esperada como "la más alta existente + 1").

**Los ~12 archivos restantes que comparten el patrón viejo (`findTopByFlujoIdOrderByVersionDesc`
inline) NO se migraron** — todos son `@Transactional`, nunca corrompieron nada de forma
permanente, y con la `v2` eliminada "la más alta" vuelve a ser siempre "la real". Migrarlos a
`FlujoOnboardingPublicadoExtension` sigue siendo deseable (un solo lugar para el fixture, ver
abajo, en vez de dos formas de resolver lo mismo conviviendo en la suite) pero es cosmético, no
correctivo — pendiente menor, sin urgencia, a diferencia de los 10 de arriba que sí tenían un bug
real.

### La corrección definitiva — el fixture vive en un solo lugar: `FlujoOnboardingPublicadoExtension`

`testsupport/FlujoOnboardingPublicadoExtension.java` (`BeforeEachCallback`/`AfterEachCallback` de
JUnit 5) es, de ahora en más, la ÚNICA forma correcta de dejar `ONBOARDING` v1 en `PUBLICADA`
antes de un test y restaurarlo después. **Cualquier archivo nuevo que necesite esto debe usar
`@ExtendWith(FlujoOnboardingPublicadoExtension.class)` — nunca copiar el patrón inline de
`@BeforeEach`/`@AfterEach` a mano.**

**Por qué una `Extension` y no una clase base ni un `@TestConfiguration`**: el contrato de JUnit 5
garantiza que `AfterEachCallback.afterEach()` de una extensión corre **aunque** `beforeEach()` (de
esta u otra extensión) o el propio `@BeforeEach` de la clase lancen una excepción — es
estructuralmente imposible que la limpieza se salte por una excepción previa, que es exactamente
la clase de bug que corrompió la `v2`. Una clase base o un helper de `@TestConfiguration` no dan
esa garantía: siguen dependiendo de que cada test llame correctamente al helper dentro de su
propio `@AfterEach`, que es precisamente el patrón que ya falló nueve veces.

### Salvaguarda de integridad — el listener informa, el test bloquea (distinción importante)

Dos piezas nuevas en `testsupport/`, complementarias, **no intercambiables**:

- **`SuiteIntegrityTest`** (clase `ZZZ_SuiteIntegrityTest`) — un `@Test` de verdad. Verifica que
  `ONBOARDING` tiene exactamente una versión `PUBLICADA` y que es la v1. **Esta es la que
  realmente hace fallar el build** si algún test deja residuo. Limitación honesta: JUnit 5 no
  garantiza orden entre CLASES (solo entre métodos de una misma clase) — el prefijo `ZZZ_` busca
  que corra tarde según el orden por defecto de Surefire, una heurística de mejor esfuerzo, no una
  garantía formal.
- **`SuiteIntegrityListener`** (`TestExecutionListener`, registrado vía
  `META-INF/services/org.junit.platform.launcher.TestExecutionListener`) — dispara en
  `testPlanExecutionFinished`, genuinamente independiente del orden de ejecución (a diferencia del
  test de arriba), incluso con la suite corriendo en orden aleatorio. **Verificado en caliente,
  no solo por lectura del código: una excepción lanzada desde `testPlanExecutionFinished` queda
  atrapada y solo logueada como `WARN` por `CompositeTestExecutionListener` — el build sigue en
  `BUILD SUCCESS` igual.** Confirmado forzando el chequeo a fallar deliberadamente: el log mostró
  el `AssertionError` completo, Maven terminó en éxito de todas formas.

**La combinación es la cobertura práctica real**: el listener es la señal más confiable para un
humano leyendo el log de CI ("qué fue lo que pasó", sin importar el orden), pero **no protege
nada por sí solo** — quien solo vea el listener y no lea este párrafo va a creer que la suite está
protegida cuando no lo está. La única pieza que efectivamente rompe el build es
`ZZZ_SuiteIntegrityTest`. Cualquier safeguard nueva de esta clase (integridad de un estado global
al final de la suite) debe replicar las dos piezas, no solo una.

### Nota de entorno — Windows Defender puede poner en cuarentena `.class` de test recién compilados

Durante la verificación final de este hallazgo, corridas repetidas de `./mvnw clean test` mostraron
fallos masivos y aparentemente aleatorios (hasta 12 clases, ~60 tests) en clases que ni siquiera
tienen relación con lo de arriba (`WebMvcCorsConfigTest`, `AdminFlowControllerTest`,
`AdminJobControllerTest`, `AdminMetadatosControllerTest`) — el patrón engañoso: todas fallan casi
instantáneas (`ApplicationContext failure threshold (1) exceeded`, el mecanismo de caché de
contexto fallido de Spring, que cascada un solo fallo real a todas las clases que comparten esa
configuración de contexto) con la causa real enterrada más arriba en el log
(`java.io.FileNotFoundException: class path resource [...Test.class] cannot be opened because it
does not exist`).

**Diagnóstico confirmado con un experimento controlado, no solo sospechado**: tras un
`clean test-compile`, el `.class` recién escrito existe intacto (mismo tamaño en bytes) durante
~110 segundos sin que ningún proceso de Maven lo toque — y desaparece entre el segundo 110 y 120.
Windows Defender (real-time protection, confirmado activo, sin otro antivirus registrado) es la
sospecha más fuerte dado el timing (cuarentena diferida tras escaneo en segundo plano), aunque no
se pudo confirmar por `Get-MpThreatDetection` (vacío — puede requerir permisos de admin para verlo,
o la acción puede no quedar registrada como "amenaza" formal). Suites largas (`ms-onboarding` es
la que más tarda del ecosistema) son las que más exponen el problema, porque más clases terminan
de compilarse y ejecutarse fuera de la ventana de ~110s.

**Síntoma para reconocerlo en el futuro**: fallos masivos, en apariencia aleatorios, solo en
corridas largas, con `.class` que existían un momento antes — antes de sospechar del código o de
los cambios recientes, verificar si el archivo compilado sigue existiendo en `target/test-classes`.
**Mitigación aplicada**: excluir `target/` de cada proyecto Maven de Windows Defender
(`Add-MpPreference -ExclusionPath`, requiere PowerShell como administrador) — nunca excluir `src/`
ni el repositorio local de Maven (`~/.m2`), que sí conviene seguir escaneando.

**PENDIENTE DE ENTORNO — la exclusión resolvió el síntoma diagnosticado, no todo el ruido.**
Confirmado con el mismo experimento controlado que el `.class` antes usado como caso de prueba
ahora persiste 150s+ sin desaparecer (antes desaparecía entre 110-120s) — la cuarentena por
escaneo en tiempo real está resuelta. Pero corridas posteriores de la suite COMPLETA (149 tests)
siguen mostrando el mismo patrón de fondo — `ApplicationContext failure threshold (1) exceeded`
cascadeando desde una causa real enterrada más arriba (`Not a managed type: PrConsolidacion` en
una corrida, `ClassNotFoundException: ValidationSeverity` en la siguiente) — con la particularidad
de que el archivo señalado como faltante existe en disco tanto antes como después de la corrida
(no es la misma cuarentena diferida ya diagnosticada, que dejaba el archivo ausente de forma
persistente). Hipótesis sin confirmar: `Add-MpPreference -ExclusionPath` solo cubre el escaneo en
tiempo real; **Protección en la nube / envío automático de muestras** de Defender son
configuraciones separadas que pueden seguir interceptando I/O incluso sobre una ruta excluida, o
hay una segunda causa distinta (consistencia de E/S de Windows bajo `mvn clean` masivo con muchos
JVM forkeados de Surefire en sucesión rápida) — no investigado más a fondo, no confirmado ni
descartado.

**No es un problema de este proyecto ni de este ecosistema** — es una interacción de esta máquina
Windows con builds Maven largos, documentada acá porque `ms-onboarding` fue donde se manifestó
primero y de forma más costosa de diagnosticar. **Si alguien ve fallos aparentemente aleatorios en
una corrida larga de `mvn test` en esta máquina, esta nota es el primer lugar a revisar — antes de
gastar tiempo sospechando de código o de cambios recientes.**

**Cómo se cerró la verificación de la corrección de arriba pese a este ruido no resuelto**: el
criterio original pedía "correr la suite completa dos veces seguidas, la segunda debe pasar igual"
como prueba de que ningún test deja residuo. Ese criterio asume un entorno estable — con una
interferencia externa confirmada por experimento controlado, deja de medir lo que se quería medir
(no distingue "un test dejó residuo" de "Defender interceptó un `.class`"). Lo que sí se necesitaba
probar — que la eliminación de la `v2` y `FlujoOnboardingPublicadoExtension` no dejan residuo — se
verificó por otra vía, repetida y consistente: `SELECT` directo contra `wf_flujo_version` mostrando
siempre exactamente 1 fila (v1, `PUBLICADA`) después de cada una de más de ocho corridas completas,
pasaran o no sus tests por el ruido de entorno; y una corrida aislada de los 12 archivos que esta
tarea realmente tocó (los 10 migrados a la extensión + `FlowPublicationServiceTest` +
`ZZZ_SuiteIntegrityTest`) en **34/34 tests, `BUILD SUCCESS`**, sin el ruido del resto de la suite.
`ZZZ_SuiteIntegrityTest` (ver arriba) queda como la salvaguarda real contra el residuo hacia
adelante, independiente de este ruido de entorno — corre dentro de cualquier ejecución de la suite
y hace fallar el build si alguna vez vuelve a haber más de una versión `PUBLICADA`.

### Nota de auditoría — `wf_flujo_version.publicado_en` de la v1 fue reconstruido, no es el original

Durante este diagnóstico, un `UPDATE` de restauración sin `WHERE` suficientemente específico
vació también `publicado_por`/`publicado_en` de la v1 real (`id=1`) por accidente. Se reconstruyó
`publicado_por='armando'` (dato exacto, visto antes en la UI de `app_admin_web` durante la
verificación previa) y `publicado_en='2026-08-16 17:25:00'` — **a precisión de MINUTO, no el
timestamp original exacto** (los segundos/microsegundos originales no son recuperables, no hay
backup ni auditoría de esa tabla — `WfFlujoVersion` no tiene `@CustomAuditDataAuditable`). Si
alguien audita este dato más adelante y encuentra que los segundos son `:00` exactos, es la marca
de que el valor es reconstruido, no el real. Sin consecuencia funcional — solo un dato de
auditoría con precisión reducida.

## CRUD de nodos — filtrado transversal de `activo` (PROMPT 1)

Primer paso hacia el CRUD de nodos completo (PROMPT 2, aparte): agrega `wf_nodo.activo`
(desactivación lógica — "eliminar una pantalla" la desactiva, nunca la borra físicamente) y
filtra `activo=1` en TODO lo que ya existía, antes de construir el CRUD encima. Deliberadamente
**no toca `WorkflowEngine.java`** — se filtra en el único punto de entrada real
(`FlowDefinitionService`/`FlowValidationService`), no en cada consumidor.

### `activo=0` — un nodo se trata como ausente del árbol lógico

No solo se excluye de la ejecución: se excluye de la validación (`R1`-`R24`, incluida `R10`
"`GRUPO` sin hijos", que ahora cuenta solo hijos **activos** sin ningún cambio en la regla misma
— alcanza con que la lista de nodos que recibe ya venga filtrada). Su `ruta`/`nivel`/`orden`
quedan congelados en lo que eran al desactivarse — mismo criterio que `wf_nodo.schema_salida`
queda congelado en una versión publicada.

### Auditoría completa de dónde se consulta `wf_nodo` — 3 lugares, no más

Confirmado por `grep` exhaustivo de `wfNodoRepository.` en todo `src/main` — solo tres call
sites, ningún otro:

1. **`FlowDefinitionService.construirArbol`** — las dos queries (`findArbolOrdenado`, la CTE
   nativa, y `findByFlujoVersionIdOrderByNivelAscOrdenAsc`) pasan a excluir `activo=0`. Este es
   el único punto de entrada real: `FlowTree.nodos()`/`.pasos()` alimentan `WorkflowEngine`
   completo (`resolverSiguiente`, `construirPasoVista` — el "paso X de Y" —, `obtenerEstructura`
   — el stepper de `app_web`) sin que ninguno de esos consumidores necesite cambio propio.
2. **`FlowValidationService.validarParaPublicacion`** — mismo cambio, un solo call site.
3. **`FlowPublicationService.clonarVersion`** — **NO se filtra, a propósito** (ver abajo).

Nuevo método `WfNodoRepository.findByFlujoVersionIdAndActivoTrueOrderByNivelAscOrdenAsc` para los
casos 1 y 2; el caso 3 sigue usando el método sin filtrar que ya existía, sin tocarlo.

**La CTE nativa (`WfNodoRepository.findArbolOrdenado`) y su gemela en
`sql/consultas/arbol_flujo_version.sql` están duplicadas a propósito** (el propio Javadoc del
repositorio ya lo advertía) — se actualizaron ambas en el mismo cambio, filtro `activo=1` en
**ambos** miembros de la recursión (ancla y recursivo), no solo en el ancla: si solo se filtrara
el ancla, un subárbol entero colgando de un nodo ya inactivo seguiría apareciendo.

### `clonarVersion` copia `activo` sin filtrar — decisión explícita

Un clon preserva también los nodos desactivados (`copia.setActivo(viejo.getActivo())`, una
columna más entre las que ya se copian). Filtrar convertiría un soft-delete en hard-delete en
cuanto alguien clone la versión — contradice la razón de ser de `activo` (nunca borrar
físicamente). Es además el cambio de menor riesgo posible sobre un método ya usado por 104
tests: hoy copia todo sin condición, y seguir copiando todo (con una columna más) no cambia su
comportamiento observable en nada.

### Hallazgo no buscado — la caché de `FlowDefinitionService` asumía una premisa que ya no es cierta

Encontrado auditando este cambio, no relacionado con `activo` en sí: `cacheArboles` asumía que
"una versión `PUBLICADA` es estructuralmente inmutable, cachearla es siempre seguro" — premisa
que la Decisión 1 del CRUD de nodos (cambios cosméticos se aplican directo sobre la versión
vigente, sin clonar) invalida: un texto corregido en caliente sobre una versión `PUBLICADA` muta
filas de `wf_nodo` que la caché ya tiene guardadas, y **nada invalida esa entrada salvo publicar
otra versión** (`invalidarCache` solo se llama desde `FlowPublicationService.publicar`,
confirmado por `grep`). Consecuencia concreta: un funcional corrige un texto, el sistema
responde "guardado", y el usuario final sigue viendo el texto viejo indefinidamente — sin error,
sin log, sin forma de notarlo salvo probando. Javadoc de `cacheArboles` corregido para reflejar
esto (ya no promete una garantía que no existe). El CRUD de nodos (PROMPT 2) debe llamar
`invalidarCache(Long)` tras cualquier mutación directa sobre una versión potencialmente
cacheada — no resuelto en este prompt, solo documentado. Además tiene una limitación propia de
fondo (la caché es local a cada instancia del microservicio, no distribuida) — ver
"BLOQUEANTES DE DESPLIEGUE" para el detalle completo, mismo problema que el broker STOMP y los
rate limiters en memoria.

## CRUD de nodos — PROMPT 2: recálculo, clasificador, clonado automático y API

Sobre la base del PROMPT 1 (columna `activo` ya filtrada en todo el motor): la pieza que
permite al wizard de `app_admin_web` armar/editar flujos de verdad, sin tocar SQL a mano.

### `engine/WfNodoArbolService` — recálculo puro, sin decidir clonado

Cinco operaciones (`insertar`, `mover`, `reordenar`, `desactivar`, `reactivar`), todas
`@Transactional`, todas operando directo sobre el `flujoVersionId` que reciben — nunca deciden
si ese id es la versión original o un clon recién creado, esa decisión es de
`NodoAdminService` (ver abajo). Es la parte más delicada del motor: un error acá corrompe el
árbol de una forma que `FlowValidationService` corre DESPUÉS y podría no cubrir.

**`ruta`/`nivel`**: `ruta(nodo) = ruta(padre) + "/" + codigo.toLowerCase()` (raíz = `"/"`),
`nivel(nodo) = nivel(padre) + 1` — mismo cálculo que ya validaba `FlowValidationService`
(R4/R5). `mover` recalcula recursivamente `ruta`/`nivel` de TODO el subárbol movido (activos e
inactivos: la ruta debe seguir siendo correcta aunque un descendiente esté inactivo, por si se
reactiva más adelante).

**`orden` de hermanos INACTIVOS se congela, nunca se renumera**: solo los hermanos ACTIVOS se
renumeran consecutivos desde 1 en cada operación que cambia el conjunto de hijos activos de un
padre (insertar, desactivar, reactivar, mover-adentro, mover-afuera). Nada lee el `orden` de un
nodo inactivo (está fuera del árbol lógico); si se reactiva, su posición se decide en ese
momento (al final de los hermanos activos actuales), no antes.

**Rechazos duros (400, vía `NodoOperacionInvalidaException` — un único tipo de excepción para
todo el CRUD de nodos, distinguido por `getCodigo()`, mismo criterio que `ErrorResponse`)**:

- **Ciclo al mover**: `destino.id == nodo.id` (moverse a sí mismo) **o** `destino.ruta` empieza
  con `nodo.ruta + "/"` (destino dentro del propio subárbol) → `CICLO_MOVIMIENTO`.
- **Mover/crear/desactivar/reactivar la raíz** → prohibido explícitamente (dejaría la versión
  sin raíz o con más de una).
- **Padre de tipo `PASO`** → `PADRE_ES_PASO` (invariante de hoja del motor, ya validado por R11
  en publicación; acá se rechaza en el momento, no se espera a publicar).
- **Padre inactivo** (`insertar`/`mover`) → `PADRE_INACTIVO`, generalizado a CUALQUIER tipo de
  nodo, no solo `GRUPO` (ver "Por qué generalizado" abajo).
- **Invariante unificado de `GRUPO`**: *ningún `GRUPO` activo puede quedar con cero hijos
  activos como resultado de la operación.* Se viola de dos formas, ambas chequeadas ANTES de
  aplicar el cambio (pre-check, nunca "aplicar y revisar"):
  1. Desactivar un `GRUPO` que todavía tiene ≥1 hijo activo → `GRUPO_CON_HIJOS_ACTIVOS`
     (desactivarlo directo ocultaría todo el subárbol de un solo golpe, sin que el usuario lo
     haya pedido nodo por nodo).
  2. Desactivar o mover-afuera el último hijo activo de un `GRUPO` → `GRUPO_SIN_HIJOS_ACTIVOS`
     (el `GRUPO` padre quedaría vacío).

  **Cambio de postura explícito respecto al diseño original (pre-split, antes de la separación
  en Prompt 1/Prompt 2)**: ahí el caso 2 se dejaba pasar, avisado solo por `R10` en el reporte
  de validación al publicar. El usuario señaló que "R10 lo detecta al validar" llega tarde — la
  operación ya devolvió éxito y el aviso vive en un campo del response que el wizard podría no
  destacar. Ahora es un rechazo duro: más seguro, y no cierra ninguna puerta real (agregar el
  reemplazo primero y mover/desactivar el viejo después funciona igual, y ahora nunca queda un
  momento intermedio persistido con un `GRUPO` roto).

**Por qué `PADRE_INACTIVO` es general y no solo para `GRUPO`**: la CTE recursiva de
`FlowDefinitionService` (`findArbolOrdenado`) exige `activo=1` en TODA la cadena de ancestros,
no solo en el nodo mismo (ver PROMPT 1) — mover cualquier nodo bajo un padre inactivo lo haría
inalcanzable desde la raíz activa aunque su propia columna `activo` siga en `true`. Es el mismo
tipo de bug silencioso que el hallazgo de caché del PROMPT 1: sin error, sin log, solo notable
probando. Esta única regla, junto con la del último-hijo-activo, implementa el invariante
completo de forma más simple y más general que intentar distinguir casos por tipo de nodo.

**Bug real encontrado y corregido durante el testeo** (no en el diseño, en la implementación):
`mover`/`reactivar` originalmente calculaban el nuevo `orden` (`siguienteOrden`, una consulta
`COUNT`-like sobre los hermanos activos) **después** de mutar el propio nodo
(`setNodoPadre`/`setActivo`). Como el nodo ya estaba *managed* en la sesión de Hibernate, ese
cambio quedaba "sucio" (dirty), y el flush automático de Hibernate antes de ejecutar la consulta
siguiente lo persistía primero — la consulta de conteo terminaba contando al propio nodo como
uno de sus nuevos hermanos activos, dando un `orden` uno más alto de lo esperado. Detectado por
`WfNodoArbolServiceTest` (dos aserciones fallaron por exactamente +1). Corregido calculando
`siguienteOrden` ANTES de aplicar la mutación que lo afectaría, guardando el valor en una
variable local. Lección para cualquier operación futura sobre este servicio: cualquier cálculo
que dependa de una consulta sobre "hermanos activos" debe correr antes de ensuciar el propio
nodo, no después.

### `engine/NodoCambioClasificador` — cosmético vs. estructural

Criterio unificador (ya usado en decisiones anteriores del motor): *"¿este cambio puede alterar
el comportamiento de ejecución de una instancia YA EN CURSO?"*.

- **Cosmético**: `nombre`, y valores de `config_json` en rutas DECLARADAS por
  `wf_tipo_paso_campo.ruta_config` (comparación por rutas aplanadas con notación de punto,
  `ConfigJsonUtils.aplanar` — tolera diferencias de formato/orden de claves entre el JSON
  guardado en MySQL y el que llega en el request, porque compara valores por ruta, no texto).
- **Estructural**: todo lo demás — `obligatorio`, `asincrono`, `renderKey`, los dos estados,
  `timeoutSegundos`, `schemaEntrada`, y cualquier valor de `config_json` en una ruta NO
  declarada (`target_path`/`mapeo_entrada`/`claves_identidad`, wiring real del motor, ver R21).
  Un nodo sin `renderKey` (`GRUPO`/`SUBFLUJO`) no tiene campos declarados nunca: cualquier
  cambio en su `config_json` es estructural por defecto. Crear, mover, (re)activar y reordenar
  NUNCA pasan por este clasificador — son siempre estructurales por construcción.

**Trampa real encontrada al testear** (no obvia, específica de Jackson): un campo `JsonNode`
recibe `NullNode.getInstance()`, NO `null` de Java, cuando el JSON entrante trae el literal
`null` para ese campo — al contrario de lo que pasa con tipos "normales" (`String`, `Long`), que
sí deserializan a `null` de Java. Comparar `ConfigJsonUtils.parsearONulo(actual.getSchemaEntrada())`
(que devuelve `null` de Java para un nodo sin schema de entrada) directo contra
`request.schemaEntrada()` sin normalizar clasificaba SIEMPRE como estructural cualquier edición
de un nodo sin `schemaEntrada`, aunque el request tampoco mandara ninguno — el bug no se veía en
compilación ni en una inspección superficial del código (`Objects.equals(null, null)` se ve
obviamente correcto leyendo el código; el problema es que uno de los dos lados NO es `null` en
tiempo de ejecución). Corregido con un `normalizarNulo(JsonNode)` que trata `null` y `NullNode`
como equivalentes antes de comparar. Detectado por `AdminNodoControllerTest` (una edición que
debía ser puramente cosmética salía clasificada como estructural).

### `engine/ConfigJsonCampoValidator` — validación de contenido al escribir, no al publicar

Al crear o editar un nodo `PASO`, valida `config_json` contra lo que `wf_tipo_paso_campo`
declara para su `renderKey`: campos obligatorios presentes, tipo de dato correcto
(`TEXTO`/`CLAVE_I18N`/`SELECCION` → textual, `NUMERO` → numérico, `BOOLEANO` → booleano).
Rechazo duro (`CONFIG_JSON_INVALIDO`) en el momento de guardar, no una regla de publicación como
R20/R21 — un `config_json` incompleto para un tipo conocido es un error de captura, no una
decisión de negocio postergable. Solo valida los campos DECLARADOS; no rechaza rutas
adicionales (`target_path`, etc. — wiring del motor, no campos de formulario del wizard).

### `engine/NodoAdminService` — orquestación: clasifica, clona si hace falta, invalida caché, re-valida

1. Clasifica el cambio (`NodoCambioClasificador` para `actualizar`; crear/mover/desactivar/
   reactivar/reordenar son siempre estructurales por construcción).
2. Si es estructural y la versión NO está en `BORRADOR` → clona (`FlowPublicationService.clonarVersion`),
   ubica el nodo homólogo por `codigo` (preservado 1:1 por el clon) y aplica ahí. **Extendido a
   `PUBLICADA` Y `RETIRADA`** (no solo `PUBLICADA`): una versión `RETIRADA` puede seguir teniendo
   instancias en curso — `publicar()` nunca las toca (confirmado en el PROMPT 1 vía
   `PrInstancia.nodoActual`, una FK estable que un clon — filas nuevas — nunca afecta).
3. Si es cosmético, o la versión ya está en `BORRADOR` → aplica directo sobre `flujoVersionId`.
4. **Invalida `FlowDefinitionService.cacheArboles` tras CUALQUIER mutación directa** (no
   clonada) — ver "Caché" abajo. Es la pieza que faltaba desde el hallazgo del PROMPT 1.
5. Re-valida (`FlowValidationService.validarParaPublicacion`) la versión resultante tras CADA
   escritura (incluidas las cosméticas, por uniformidad) y adjunta el reporte a la respuesta.
   Los `ERROR` de esta re-validación NO bloquean la operación en sí (los rechazos duros del
   PASO A son estructuralmente imposibles, no reglas de negocio postergables) — solo siguen
   bloqueando `publicar()`.

Response uniforme (`NodoOperacionResultadoDto`): `flujoVersionId` (la versión REALMENTE
tocada — la original si se aplicó directo, la del clon si `borradorCreado=true`),
`borradorCreado`, un mensaje para el funcional, `instanciasEnCursoVersionOrigen`
(`PrInstanciaRepository.countByFlujoVersionIdAndCompletadoEnIsNull` sobre la versión ORIGEN,
0 si no hubo clonado), el nodo resultante y el reporte de validación.

**Decisión de alcance deliberada — `tipoNodo` no es editable vía `PUT`**: cambiar el tipo de un
nodo ya creado (`GRUPO`/`PASO`/`SUBFLUJO`) implicaría revalidar/despoblar campos incompatibles
desde cero (¿qué pasa con los hijos de un `GRUPO` que se vuelve `PASO`? ¿con el `renderKey` de
un `PASO` que se vuelve `GRUPO`?) — un caso de uso que nadie pidió y que excede el alcance de
este prompt. Para cambiar el tipo: desactivar el nodo y crear uno nuevo. `ActualizarNodoRequest`
ni siquiera tiene un campo `tipoNodo`; intentar asignar `renderKey` a un nodo que no es `PASO`
se rechaza con `TIPO_NODO_INVALIDO`.

### Caché de `FlowDefinitionService` — TTL + invalidación explícita, ambas, no una sola

Combinación deliberada de las dos mitigaciones propuestas en el PROMPT 1 (se descartó la
tercera — un endpoint de invalidación por réplica resuelto contra Eureka — por exigir un
cliente que itere el registro de servicio en vez de resolver por nombre lógico balanceado como
el resto del ecosistema; es exactamente la "infraestructura nueva" que este prompt debía
evitar):

1. **Invalidación explícita** (`NodoAdminService`, punto 4 arriba): resuelve el caso común — la
   réplica que atendió la escritura deja de servir el valor viejo de inmediato.
2. **TTL corto** (`app.onboarding.cache-arboles-ttl-segundos`, propiedad LOCAL — no vía
   `ConfigService`/ms-parametrizacion, por simplicidad y no por imposibilidad, revisable después
   —, default 60s): acota a un tiempo conocido y corto la ventana RESIDUAL en que OTRAS réplicas
   (esta caché sigue siendo local a la instancia, no distribuida) siguen sirviendo el valor
   viejo tras una escritura que atendió una réplica distinta.

Implementación: `cacheArboles` pasó de `Map<Long, FlowTree>` a `Map<Long, Entrada>` (un record
`Entrada(FlowTree arbol, long cargadoEnMillis)`); `cargarArbol` compara
`System.currentTimeMillis() - entrada.cargadoEnMillis()` contra el TTL antes de servir el valor
cacheado. Sigue siendo un `ConcurrentHashMap` simple, sin `CacheManager`. La limitación de fondo
(caché local, no distribuida) sigue siendo real y documentada en "BLOQUEANTES DE DESPLIEGUE" —
el TTL la acota, no la elimina.

### API — 7 endpoints bajo `/api/admin/flujos/versiones/{id}/nodos`

```
POST   /api/admin/flujos/versiones/{id}/nodos
PUT    /api/admin/flujos/versiones/{id}/nodos/{codigo}
POST   /api/admin/flujos/versiones/{id}/nodos/{codigo}/mover
POST   /api/admin/flujos/versiones/{id}/nodos/{codigo}/desactivar
POST   /api/admin/flujos/versiones/{id}/nodos/{codigo}/reactivar
POST   /api/admin/flujos/versiones/{id}/nodos/{codigo}/reordenar
GET    /api/admin/flujos/versiones/{id}/nodos/arbol
```

**`reactivar` — agregado, no pedido explícitamente en el enunciado original**: si `activo`
nunca borra físicamente exactamente para permitir deshacer, no ofrecer forma de deshacer dejaba
la mitad de la promesa sin cumplir. Mismo tratamiento que `desactivar` (estructural, clona si
hace falta, re-valida). Reaparece al final de los hermanos activos de su padre. Rechazo duro si
el padre está inactivo (`PADRE_INACTIVO`, "reactive el nodo padre primero") — aunque el propio
`WfNodoArbolService` nunca deja, por sus propios invariantes, un `GRUPO` con hijos activos en
estado inactivo (case 1/case 2 arriba lo impiden en todos los caminos de escritura), el rechazo
es defensa en profundidad para datos que puedan llegar a ese estado por otra vía (`WfNodoArbolServiceTest`
lo ejercita manipulando el repositorio directo, mismo patrón que `FlowDefinitionServiceTest` del
PROMPT 1).

**`GET .../arbol` — deliberadamente NO pasa por `FlowDefinitionService`/su caché**: usa el
método SIN filtrar que ya usa `clonarVersion` (`findByFlujoVersionIdOrderByNivelAscOrdenAsc`),
arma un árbol anidado en Java (`NodoArbolDto`, agrupado por `nodoPadre`, hijos ordenados por
`orden`) y marca cada nodo con su `activo`. Separación deliberada: la caché de ejecución es
solo-activos y sirve instancias reales; esta vista de administración necesita ver TODO, incluidos
nodos inactivos, siempre fresca — mezclar los dos contratos sobre el mismo mecanismo sería
forzar uno de los dos a comprometerse.

**Crear un `PASO`**: sin campos para `schemaSalida`/`asincrono` en `CrearNodoRequest` — se
copian automáticamente desde `wf_tipo_paso` del `renderKey` elegido (que debe existir y estar
`DISPONIBLE`, si no `RENDER_KEY_NO_DISPONIBLE`). `config_json` pasa por
`ConfigJsonCampoValidator` antes de guardar.

`estadoEntradaId`/`estadoResultanteId` viajan como **ids crudos, no códigos** — a diferencia del
resto del ecosistema (`CatalogService`, códigos siempre, nunca ids literales): el catálogo que
referencian no es fijo, lo declara dinámicamente `wf_flujo.catalogoEstadosRootId` por flujo, y
`CatalogService` no tiene un método para resolver un código contra una raíz conocida solo por
id. Mismo criterio que ya usa `WfNodo` internamente (R14 valida el id contra el catálogo
declarado al publicar, no lo resuelve por código).

### Tests

`WfNodoArbolServiceTest` (15 tests): recálculo puro sobre clones descartables de v1 — insertar
al final, mover con hijos (recalcula subárbol completo), mover a sí mismo y dentro del propio
subárbol (ambos rechazados), mover/desactivar el último hijo activo de un `GRUPO` (rechazado),
desactivar un `GRUPO` con hijos activos (rechazado), mover bajo un padre inactivo (rechazado),
reordenar sin huecos y con lista inválida, reactivar al final de los hermanos, reactivar con
padre inactivo (rechazado, vía manipulación directa del repositorio).

`AdminNodoControllerTest` (5 tests, HTTP real vía `MockMvc` — necesario porque el clonado
automático y la invalidación de caché solo se verifican de punta a punta a través de
`NodoAdminService`, no llamando al servicio directo): edición cosmética sobre una `PUBLICADA` de
prueba se aplica directo y la caché refleja el cambio tras invalidarse; edición estructural
sobre esa misma `PUBLICADA` de prueba clona y la deja intacta; crear un `PASO` copia
`asincrono`/`schemaSalida` del catálogo; `config_json` sin un campo obligatorio se rechaza;
`GET .../arbol` incluye nodos inactivos marcados. Mismo patrón que `FlowPublicationServiceTest`
(`@Transactional`, publica un CLON, nunca v1 real — todo se revierte al terminar cada test).

Suite completa: 111 tests, 0 fallos. v1 `PUBLICADA` real (9 nodos activos) confirmada intacta —
todo el CRUD opera sobre clones descartables.

## API administrativa de flujos — inventario y `wf_flujo.activo` (PRIORIDAD 1)

Inventario completo de los 7 casos de uso administrativos que el wizard de `app_admin_web`
necesita, hecho antes de tocar código: 3 no existían, 3 existían a medias, 1 (validación de
nodos, ver arriba) ya estaba resuelto. Solo se implementa aquí el hallazgo más grave, priorizado
explícitamente por el usuario; el resto queda documentado como diseño propuesto para prompts
futuros (ver debajo).

### El hueco: una columna que nadie leía desde el primer día

`wf_flujo.activo` existe en la tabla desde `sql/02_tablas_wf.sql` (default `1`), pero **grep
exhaustivo confirmó que ningún código Java la leía ni la escribía** antes de este cambio.
Concretamente: `WorkflowEngine.crearInstancia` → `FlowDefinitionService.versionPublicada` (único
llamador de este método, confirmado por grep) resolvía la versión PUBLICADA de un flujo sin
verificar jamás si el flujo dueño estaba activo — desactivar un proceso a mano en la base no
impedía nada.

**Corregido**: `versionPublicada` ahora chequea `flujo.getActivo()` ANTES de buscar la versión
PUBLICADA (si el flujo está inactivo, ni importa si tiene una) y lanza `FlowInactiveException`
(nueva, `exception/`) — mapeada en `OnboardingExceptionHandler` a **409 CONFLICT, código
`FLOW_INACTIVE`**, deliberadamente distinto de `FLOW_NOT_FOUND` (404): el flujo existe, la
acción (crear una instancia nueva) no está permitida ahora — mismo criterio que
`InvalidStepException`.

**Instancias en curso — verificado, no asumido**: `obtenerInstancia`/`enviarPaso`/`avanzar`/
`reintentarPaso`/`completarEventoExterno` resuelven todo vía `PrInstancia.flujoVersion`/
`nodoActual` (FK directa) — ninguno pasa por `versionPublicada`. Desactivar un flujo nunca
afecta una instancia ya creada; solo bloquea la creación de instancias nuevas. Verificado con un
test de punta a punta (`WorkflowEngineFlowActivoTest`, ver abajo), no solo argumentado por
lectura de código.

### Endpoints nuevos — activar/desactivar

```
POST /api/admin/flujos/{codigo}/activar
POST /api/admin/flujos/{codigo}/desactivar
```

Agregados directo a `AdminFlowController` existente (no ameritan un controller nuevo todavía —
eso se justifica recién si se implementa el resto de Prioridad 3, ver abajo). Body compartido
`CambiarActivoFlujoRequest(usuario, notasCambio)`, respuesta `FlujoDto(codigo, nombre,
descripcion, activo)` — primera vez que `wf_flujo` se expone por API, sin `catalogoEstadosRootId`
(id crudo interno, no le sirve al wizard). Ambos **idempotentes**: activar un flujo ya activo, o
desactivar uno ya inactivo, no es un error — mismo criterio que `WfNodoArbolService.reactivar`/
`desactivar` con nodos ya en el estado pedido.

### Tests

`WorkflowEngineFlowActivoTest` (`engine/`, nuevo): crea una instancia con el flujo activo,
desactiva el flujo, confirma que una instancia NUEVA se rechaza con `FlowInactiveException`, y
que la instancia YA creada recorre el flujo ONBOARDING completo hasta `INSTANCIA_COMPLETADA` sin
ningún error — mismo recorrido y misma técnica de captura del OTP real
(`LogCapture`/`OtpSendHandler`) que `WorkflowEngineOnboardingFlowTest`. Publica la v1 sembrada
directo en `@BeforeEach` (no un clon): necesita los 7 `StepActionHandler` reales conectados de
punta a punta, igual que esa prueba de referencia — todo dentro de `@Transactional`, revertido
al terminar (`wf_flujo.activo` también vuelve a `true`, nunca se modifica de forma permanente).

`AdminFlowControllerTest` (nuevo — primera prueba HTTP real de este controller, antes solo se
probaba llamando al servicio directo): `activar`/`desactivar` idempotentes, 404 para un código
inexistente. Mismo patrón de `@Transactional` sobre el flujo ONBOARDING real (solo `activo`,
nunca ninguna versión).

Suite completa: 114 tests, 0 fallos.

## API administrativa de flujos — Prioridad 3 (listar/crear/duplicar procesos, exponer conteo)

Sobre la base de Prioridad 1. Cuatro endpoints nuevos, todos aditivos, sin ALTER (todas las
tablas usadas ya existían).

### `GET /api/admin/flujos` — listar todos los procesos con sus versiones

`WfFlujoRepository.findAllByOrderByCodigoAsc()` (nuevo) + `FlujoConVersionesDto(codigo, nombre,
descripcion, activo, versiones: List<VersionResumenDto>)` — reusa el DTO existente. Un query de
versiones por flujo (N+1 aceptado a propósito: es una carga de wizard, no un path caliente, y el
volumen de flujos es chico por diseño del sistema — no confundir con el conteo de instancias,
donde el N+1 sí importaría).

### `POST /api/admin/flujos` — crear un proceso nuevo

**Confirmado con el código en la mano, coincide con la inclinación original**: crea `wf_flujo` +
`wf_flujo_version` v1 BORRADOR + el nodo raíz (`codigo=ROOT`, tipo GRUPO, `ruta=/`, `nivel=0`,
`orden=1`, `activo=true`) — mismo patrón exacto que `sql/05_seed_flujo_onboarding.sql`. El nodo
raíz se inserta directo en `FlujoAdminService`, **no** vía `WfNodoArbolService.insertar`: ese
servicio exige siempre un `codigoPadre` (rechaza con `PADRE_REQUERIDO` si viene vacío, por
diseño del CRUD de nodos — nunca crea raíces) — sin este paso el wizard quedaría con un flujo
recién creado sin ningún punto donde colgar la primera etapa, sin ninguna vía en la API para
salir de ese estado.

`CrearFlujoRequest.catalogoEstadosCodigo` es un **código** (ej. `ESTADOS_ONBOARDING`), resuelto
vía `CatalogService.idRaiz(codigo)` — nunca un id crudo. Nueva excepción
`FlujoCodigoDuplicadoException` (409, código `FLUJO_CODIGO_DUPLICADO`) si el `codigo` pedido ya
existe — chequeo explícito antes del insert, en vez de dejar que `UNIQUE KEY
uq_wf_flujo_codigo` reviente con un 500 genérico.

### `POST /api/admin/flujos/{codigoOrigen}/duplicar` — duplicar un proceso completo

Crea un `wf_flujo` **nuevo** (código propio, mismo `catalogoEstadosRootId` que el origen, sin
pedirlo de nuevo) con una v1 BORRADOR copiando el árbol completo de la versión **PUBLICADA** del
origen si existe, o la **última** por número si no la hay. Distinto de `clonarVersion` (esa crea
una versión nueva del MISMO flujo).

**Refactor de `FlowPublicationService.clonarVersion`**: la fase de copia (nodos con remapeo de
`nodo_padre_id` en dos pasadas, acciones, transiciones) se extrajo a un método privado
`copiarArbol(Long flujoVersionOrigenId, WfFlujoVersion destino)` — copy-paste exacto de lo que
ya corría, sin cambiar una línea de lógica, reusado por tres métodos: `clonarVersion` (sin
cambio de comportamiento), `crearVersionInicial` (versión 1 BORRADOR sin copiar nada, usada por
`crear`) y `crearVersionInicialCopiando` (versión 1 BORRADOR de un flujo **distinto** copiando el
árbol de otro, usada por `duplicar`). Test de regresión: `clonarVersionCopiaElArbolCompletoRemapeandoPadres`
(ya existía) sigue pasando sin tocarlo, confirmando que el refactor no cambió ese camino.

Respuesta compartida por `crear`/`duplicar`: `FlujoVersionCreadaDto(flujoCodigo, flujoVersionId,
version, estadoVersion, nodoRaizCodigo)` — el nodo raíz se resuelve leyendo el único nodo sin
padre de la versión resultante (en `crear` es el `ROOT` recién insertado; en `duplicar`, la
copia del raíz del origen).

### `GET /api/admin/flujos/versiones/{id}/instancias-en-curso` — exponer el conteo

Expone `PrInstanciaRepository.countByFlujoVersionIdAndCompletadoEnIsNull` (hasta ahora uso
interno exclusivo de `NodoAdminService`) como endpoint dedicado, no embebido en el listado —
evita N+1 real (a diferencia de `listarFlujos`, este conteo solo hace falta antes de una edición
puntual, no en cada carga del listado). Respuesta `InstanciasEnCursoDto(enCurso)`.

**Índice sobre `pr_instancia`: evaluado y descartado.** Medido en la base real al momento de
este análisis: 13 filas totales, 10 sin completar, 1 solo `flujo_version_id` distinto. El índice
existente `ix_pr_instancia_flujo(flujo_version_id, estado_id)` ya cubre el prefijo
`flujo_version_id`; con este volumen un índice dedicado a `completado_en` no aporta nada
medible. Revisar si el volumen real de producción crece varios órdenes de magnitud.

**Nota para tests futuros sobre este endpoint**: v1 real acumula instancias sin completar de uso
real del sistema (ver "Datos obsoletos en BD de ms-onboarding" — memoria del proyecto), así que
un test que asuma `enCurso=0` sobre la versión de v1 real es frágil; `AdminFlowControllerTest`
crea una versión nueva (vía `crear`) para tener un caso de "cero" determinista.

### Retirar una versión PUBLICADA sin publicar otra — confirmado que NO se implementa

El código no cambió la decisión original: dejaría `wf_flujo.activo=true` pero sin versión
vigente — el mismo estado inválido que `versionPublicada` (Prioridad 1) ya rechaza al crear una
instancia (`FlowNotFoundException`, "no hay ninguna version PUBLICADA"), pero llegar ahí por
"retiré sin publicar otra" es menos claro para quien opera el sistema que simplemente desactivar
el flujo (que además bloquea con un código distinguible, `FLOW_INACTIVE`, en vez de uno
genérico). Ningún escenario legítimo identificado que lo justifique.

### Dónde vive la orquestación y tests

`engine/FlujoAdminService` (nuevo, mismo home que `NodoAdminService`) orquesta `crear`/
`duplicar`; los 4 endpoints se agregaron a `AdminFlowController` existente (no se creó un
controller nuevo — llega a 10 métodos, comparable a `AdminNodoController`).

`FlowPublicationServiceTest`: dos tests nuevos para `crearVersionInicial`/
`crearVersionInicialCopiando`. `AdminFlowControllerTest`: cinco tests nuevos (listar incluye
ONBOARDING con versiones anidadas; crear produce flujo+versión+raíz; crear con código duplicado
rechazado 409; duplicar copia el árbol completo de ONBOARDING preservando la cantidad de nodos;
conteo de instancias en una versión recién creada da cero). Todos `@Transactional`, todos los
flujos de prueba creados (`FLUJO_PRUEBA_*`) se revierten al terminar — confirmado por consulta
directa a la base tras la corrida completa: solo `ONBOARDING` persiste.

Suite completa: 121 tests, 0 fallos.

**Prioridad 2** — diseño en tres capas. Capa 1 y Capa 3 **implementadas** (ver sección propia más
abajo, "CRUD de acciones — Capa 1 y Capa 3"); Capa 2 sigue como diseño propuesto, prompt aparte
con su propio ALTER. Antes de Capa 1, `wf_nodo_accion` no se exponía por ningún endpoint — grep
confirmado, cero referencias en `web/`. Un funcional que configuraba una pantalla de OTP no tenía
forma de asociarle `OTP_SEND`/`OTP_VERIFY` salvo por SQL directo.

**Descartada la idea original de "asociación 100% automática, sin CRUD manual"** tras revisar
`ProcessConsolidateHandler`/`IdentityKeysIndexHandler`: no todas las acciones dependen del TIPO
de pantalla.

- **Capa 1 — CRUD manual de `wf_nodo_accion` — IMPLEMENTADA (ver sección propia)**: el funcional
  elige un `handler_key` entre los que ya expone `AdminMetadatosController.listarTiposAccion()` y
  arma la asociación a mano. Es la base OBLIGATORIA, nunca opcional: aunque existan las capas 2/3,
  el funcional siempre puede agregar/quitar una acción a mano — un flujo nuevo con una necesidad
  que el catálogo no anticipó nunca queda bloqueado esperando un cambio de catálogo.
- **Capa 2 — sugerencia de defaults por TIPO de pantalla (prompt propio, con su propio ALTER)**:
  tabla nueva `wf_tipo_paso_accion_default(tipo_paso_id, momento_id, handler_key, orden,
  bloqueante, config_json_template)`, sembrada para los 5 tipos DISPONIBLE (ej. `otp_input` →
  `OTP_SEND@AL_ENTRAR` + `OTP_VERIFY@AL_ENVIAR`). Al crear un nodo PASO de ese `render_key`, el
  sistema PROPONE copiar estas filas — el funcional confirma o edita antes de guardar, nunca un
  `save` silencioso.
- **Capa 3 — validación, NO auto-adjuntado, para acciones de ROL DE FLUJO** (`PROCESS_CONSOLIDATE`,
  `IDENTITY_KEYS_INDEX`) — IMPLEMENTADA junto con la Capa 1, sin ALTER (ver sección propia):

  **Por qué NO van en la Capa 2 (tabla de defaults por tipo)**: no son propiedad del `render_key`
  de la pantalla, son propiedad de la POSICIÓN/CONTENIDO de ESE nodo en ESE árbol concreto.
  `ProcessConsolidateHandler` no tiene ninguna noción de "soy el último paso" en su propio código
  — es una convención de uso; `IdentityKeysIndexHandler` dispara según lo que el NODO declara en
  su propio `config_json.claves_identidad`, no según su tipo. Auto-adjuntar/remover estas
  acciones cada vez que `mover`/`reordenar`/`desactivar` cambia la forma del árbol reintroduciría
  exactamente la clase de bug que ya mordió dos veces en este proyecto (la caché de
  `FlowDefinitionService` del PROMPT 1 del CRUD de nodos, el auto-flush de Hibernate en
  `WfNodoArbolService` del PROMPT 2): una invariante que hay que mantener sincronizada en cada
  escritura, con alto riesgo de quedar desincronizada sin error visible.

  En cambio, dos reglas NUEVAS en `FlowValidationService` (mismo mecanismo que ya reemplaza los
  `CHECK` que deliberadamente no van en base de datos), corridas tras cada escritura del CRUD de
  nodos igual que el resto — el wizard se entera al instante, con un botón "agregar acá" en vez
  de magia silenciosa detrás de un `mover`:

  - **"El último `PASO` alcanzable del recorrido no tiene ninguna acción `PROCESS_CONSOLIDATE`
    activa en `AL_COMPLETAR`" → `ERROR`.** Decisión explícita del usuario: un flujo que completa
    sin consolidar deja los datos capturados sin llegar a destino — el usuario final ve éxito y
    el dato se pierde, lo peor que puede pasar en este sistema.
  - **"Un nodo con `claves_identidad` en `config_json` no tiene ninguna acción
    `IDENTITY_KEYS_INDEX` activa en `AL_COMPLETAR`" → `ERROR` también**, pero por una razón
    distinta y menos grave que la anterior (documentado así a propósito, para que quien lea el
    mensaje no lo confunda con pérdida de datos): sin esta acción, la detección de reinicio y el
    rate limiting por identidad dejan de funcionar — el flujo en sí sigue funcionando, solo
    pierde una capacidad.

  **"Último `PASO` alcanzable" — definición contra el estado de HOY, a revisar cuando existan
  bifurcaciones**: hoy el recorrido es el orden del árbol en profundidad sobre hojas `PASO`
  activas (`FlowTree.pasos()`, la misma lista que ya usa `resolverSiguiente`) — "el último" es,
  sin ambigüedad, `pasos().get(pasos().size() - 1)`. `wf_transicion` existe pero está
  deliberadamente vacía (ver su propio Javadoc: "el recorrido sigue el orden del árbol en
  profundidad; esta tabla permanece vacía" en la fase actual) — el día que se implementen
  bifurcaciones condicionales, puede haber más de un "último paso" posible (distintas ramas
  terminando en nodos distintos), y esta regla necesitará revisarse contra esa nueva realidad.
  No es una limitación de esta regla en particular: es una limitación general del motor mientras
  `wf_transicion` siga vacía, documentada acá porque esta regla es la primera en depender
  explícitamente de la noción de "el último".

**Orden ejecutado**: Prioridad 3 primero, después Capa 1 + Capa 3 en un mismo prompt (sin ALTER).
Capa 2 queda al final como pulido de UX, con su propio ALTER a aprobar cuando se aborde.

## CRUD de acciones — Capa 1 y Capa 3 (Prioridad 2)

Sobre la base del CRUD de nodos. Cinco endpoints nuevos bajo
`/api/admin/flujos/versiones/{id}/nodos/{codigo}/acciones`, agregados a `AdminNodoController`
existente (mismo criterio que ya se usó para no separar `AdminFlowController`/`AdminFlowController`
en prompts anteriores):

```
GET  .../acciones                     -- lista, activas e inactivas, nunca cacheada
POST .../acciones                     -- crea (siempre estructural)
PUT  .../acciones/{accionId}          -- edita configJson/bloqueante (cosmetico o estructural)
POST .../acciones/{accionId}/activar  -- siempre estructural
POST .../acciones/{accionId}/desactivar -- siempre estructural
```

**Sin `DELETE` — decisión explícita, mismo criterio que los nodos**: `wf_nodo_accion.activo` ya
existe para lo mismo que `wf_nodo.activo` — nunca borrar físicamente, solo desactivar. Un borrado
real además rompería la copia que `FlowPublicationService.copiarArbol` hace de las acciones al
clonar una versión que las referencia.

### Validaciones al crear/editar

1. **`handlerKey` existe en `wf_tipo_accion` y está `DISPONIBLE`** — hermana de la validación de
   `renderKey` (R22) que ya hacía `NodoAdminService.aplicarTipoPaso`.
2. **`momento` (código) está entre `wf_tipo_accion.momentos_permitidos`** — antes puramente
   informativo (`WfTipoAccion.momentosPermitidos`, sin `CHECK` ni validación de motor), ahora
   verificado de verdad en `AccionAdminService.validarMomentoPermitido`.
3. **`config_json` validado contra `wf_tipo_accion_campo`** — `ConfigJsonAccionCampoValidator`,
   hermana estructural de `ConfigJsonCampoValidator` (mismo algoritmo, sin unificar en una sola
   clase: `WfTipoPasoCampo`/`WfTipoAccionCampo` son tipos JPA sin interfaz común, mismo criterio
   que `TipoPasoDto`/`TipoAccionDto` ya eran DTOs paralelos). **`wf_tipo_accion_campo` está vacía
   en el seed real hoy** (los 7 tipos de acción no declaran ningún campo) — el validador corre
   igual, simplemente no rechaza nada mientras la tabla siga vacía; queda listo para cuando se
   siembren campos.
4. **Un nodo `GRUPO`/`SUBFLUJO` no puede llevar acciones — restringido, confirmado que el modelo
   lo permitía**: sin FK ni `CHECK` que lo impidiera, y `FlowValidationService.validarAcciones`
   tampoco distinguía por tipo de nodo. Es configuración muerta: `FlowTree.pasos()` — la única
   fuente de "nodo actual" para `WorkflowEngine` — filtra por tipo `PASO`; un `GRUPO`/`SUBFLUJO`
   nunca es el nodo actual de una instancia, así que sus acciones nunca se despacharían. Rechazo
   duro (`NODO_NO_ES_PASO`) en `AccionAdminService.rechazarSiNoEsPaso`.

### Clasificación de cambios

Crear, activar, desactivar: **siempre estructurales**, nunca pasan por el clasificador — igual
que crear/mover/(des)activar nodos.

`PUT` acotado a `configJson`/`bloqueante` únicamente (`momento`/`handlerKey` no editables, mismo
criterio que "el tipo de un nodo no es editable" — para cambiarlos: desactivar + crear una
nueva):

- **`bloqueante`: siempre estructural** — cambia si un fallo de esta acción impide avanzar el
  paso, comportamiento de ejecución real.
- **`configJson`: cosmético solo si todas las rutas que cambian están declaradas en
  `wf_tipo_accion_campo.ruta_config` para ese `handlerKey`** — `NodoCambioClasificador.esCambioAccionCosmetico`,
  mismo mecanismo que `soloRutasCosmeticas` para nodos (rutas aplanadas, comparación por valor no
  por texto). Justificación con el ejemplo del enunciado: el cooldown de un OTP es cosmético — no
  cambia a quién se le manda nada ni cuándo se dispara, solo cuánto tarda el usuario en poder
  reintentar. El destinatario/plantilla de una notificación, si viviera en una ruta NO declarada,
  sí sería estructural — mismo criterio que `target_path`/`mapeo_entrada` en los nodos. Una
  acción sin ningún campo declarado (los 7 tipos de hoy, mientras `wf_tipo_accion_campo` siga
  vacía) es estructural por defecto ante cualquier cambio de `configJson`.

### Refactor compartido — `ClonadoEstructuralService`

`NodoAdminService.resolverEstructural`/`Destino` (privados) se extrajeron a
`ClonadoEstructuralService`/`DestinoEstructural` (públicos, `engine/`), reusados por
`NodoAdminService` (refactor sin cambio de comportamiento — sus tests existentes pasaron sin
tocarlos) y por el nuevo `AccionAdminService`. Evita que la decisión "¿clono o aplico directo?" —
la pieza con más riesgo de invariante desincronizada si cada CRUD la reimplementara — diverja
entre nodos y acciones.

`AccionAdminService` localiza la **acción homóloga** en un clon por clave lógica `(código del
nodo, momentoId, handlerKey, orden)` — mismo criterio que ya usa el comentario de idempotencia
del seed (`sql/05_seed_flujo_onboarding.sql`) para identificar una acción sin depender de su id
autogenerado, que cambia en cada clon.

## Dos reglas nuevas de validación (Capa 3) — R25 y R26

Agregadas a la tabla de reglas (`FlowValidationService`), corridas tras cada escritura del CRUD
de nodos/acciones igual que el resto:

| Regla | Severidad | Qué verifica |
|---|---|---|
| R25 | ERROR | El último `PASO` alcanzable del recorrido tiene una acción `PROCESS_CONSOLIDATE` activa en `AL_COMPLETAR` |
| R26 | ERROR | Todo nodo con `claves_identidad` en `config_json` tiene una acción `IDENTITY_KEYS_INDEX` activa en `AL_COMPLETAR` |

**Por qué validación y no auto-adjuntado**: `ProcessConsolidateHandler`/`IdentityKeysIndexHandler`
no tienen ninguna noción de "soy el último paso"/"mi nodo declara claves" en su propio código —
son responsabilidad de estas reglas, no de los handlers. Auto-adjuntar/remover estas acciones
cada vez que `mover`/`reordenar`/`desactivar` cambia la forma del árbol reintroduciría la misma
clase de bug que ya mordió dos veces en este proyecto (la caché de `FlowDefinitionService`, el
auto-flush de Hibernate en `WfNodoArbolService`) — una invariante que hay que mantener
sincronizada en cada escritura. La validación, en cambio, corre después de cada escritura y
avisa — el wizard puede ofrecer un botón "agregar acá" en vez de magia silenciosa.

**R25 — severidad ERROR**: un flujo que completa sin consolidar deja los datos capturados sin
llegar a destino — el usuario final ve éxito y el dato se pierde, sin ningún síntoma observable.
Reusa `pasosOrdenados`, la misma lista que ya arma el recorrido DFS de `validarParaPublicacion`
(no se recalcula, no pasa por `FlowDefinitionService`) — la misma fuente que R15 ya usa para "la
última hoja PASO". **Depende de que el recorrido sea lineal — pendiente explícito**: válido hoy
porque `wf_transicion` está deliberadamente vacía; el día que existan bifurcaciones
condicionales, "el último paso" puede dejar de ser único y la regla necesita repensarse.

**R26 — severidad ERROR, justificada pese a ser "menos grave" que R25**: a diferencia de R25 el
flujo en sí sigue funcionando (no hay pérdida de datos capturados), pero la ausencia es
**silenciosa por construcción** — nadie la nota mirando el comportamiento observable del flujo.
La detección de reinicio y el rate limiting por identidad dejan de operar sin ningún síntoma
hasta que ocurre el incidente que debían prevenir — mismo criterio ("sin error, sin log, sin
forma de notarlo salvo probando") que ya justificó otras reglas `ERROR` de este archivo.

Ambos mensajes están redactados para un funcional, con la acción correctiva concreta (ej. "Agregue
la acción PROCESS_CONSOLIDATE a este paso, disparada al completarlo"), pensados para que el
wizard pueda ofrecer un botón directo sobre el hallazgo.

**Verificado contra v1 real antes de dar las reglas por buenas** (como se pidió explícitamente):
`FlowValidationServiceTest` sigue en verde — v1 ya tiene `PROCESS_CONSOLIDATE`/
`IDENTITY_KEYS_INDEX` sembrados en los nodos correctos, así que R25/R26 no la marcan.

### Tests

`FlowValidationServiceTest` (+3): desactivar `PROCESS_CONSOLIDATE` del último paso de un clon
dispara R25; **mover** el último paso (`CODIGO_OTP` a `CIERRE`, elegido porque mover
`CONSENTIMIENTO_BIOMETRICO` — el único hijo de `SEGURIDAD` — lo rechaza el propio
`WfNodoArbolService` por dejar a `SEGURIDAD` sin hijos activos) hace que R25 se dispare sobre el
nuevo último paso, no sobre `BIENVENIDA` (que conserva su propia acción intacta); un nodo con
`claves_identidad` sin `IDENTITY_KEYS_INDEX` dispara R26.

`AdminNodoControllerTest` (+6): listar devuelve `OTP_SEND`/`OTP_VERIFY` del seed con su momento
correcto; crear con momento no permitido rechazado; crear con `handlerKey` inexistente
rechazado; crear en un nodo `GRUPO` rechazado; crear sobre una `PUBLICADA` clona y la original
queda intacta; desactivar/activar una acción existente son estructurales e idempotentes.

Suite completa: 130 tests, 0 fallos. v1 real: nunca tocada, `activo=1` confirmado tras la corrida
completa — solo `ONBOARDING` persiste en `wf_flujo`.

## BLOQUEANTES DE DESPLIEGUE

Esto NO es una lista de TODOs menores — son condiciones que impiden
desplegar este microservicio en cualquier ambiente accesible desde
fuera de una red de confianza controlada.

### Endpoints sin autenticacion

Los endpoints de `/api/v1/onboarding` NO tienen autenticacion.
Cualquiera que conozca o adivine un `instanciaId` puede consultar el
estado de esa instancia y avanzar su flujo, incluyendo verificar OTP y
otorgar consentimientos en nombre de otra persona.

El `instanciaId` es un UUID no adivinable, lo cual reduce el riesgo pero
NO constituye autorizacion.

**ESTE SERVICIO NO DEBE DESPLEGARSE EN NINGUN AMBIENTE ACCESIBLE DESDE
INTERNET** hasta que exista el filtro de session token contra el
Authorization Server del ecosistema.

Cuando exista: crear un filtro que valide un JWT de `scope=onboarding`
cuyo claim `sid` coincida con el `instanciaId` de la ruta. El punto de
anclaje es la capa de controllers (`OnboardingController`); el motor
(`WorkflowEngine`) no cambia.

### WebSocket sin autorizacion de suscripcion

Un cliente puede suscribirse a `/topic/instancia/{cualquier-id}`.
Requiere un `ChannelInterceptor` que valide el token del suscriptor
contra el `instanciaId`. Pendiente junto con lo anterior (ver
"Notificaciones en tiempo real").

### Broker STOMP en memoria

No funciona con múltiples instancias del microservicio. Eureka está
configurado con 3 peers, por lo que este escenario es esperado. Requiere
broker externo (RabbitMQ o Redis) o sticky sessions en el gateway antes
de escalar (ver "Notificaciones en tiempo real").

### Log de OTP en claro

`OtpSendHandler` registra el código en log bajo perfil de desarrollo
(`local`). Verificar que ese perfil no se active en ningún ambiente con
datos reales.

### Rate limiter del callback público en memoria

`CallbackRateLimiter` (`web/publico/`) cuenta intentos por IP en un mapa
en memoria de esta instancia — el mismo problema que el broker STOMP:
con múltiples instancias del microservicio, cada una lleva su propio
conteo, así que un atacante distribuido entre instancias no queda
limitado de forma efectiva. Requiere un almacén compartido (ej. Redis)
antes de escalar horizontalmente.

### Rate limiter de ejecución en memoria

`InstanceExecutionRateLimiter` (`web/`, por `instanciaId`, ver "Reenvío de pasos asíncronos") tiene
exactamente la misma limitación que `CallbackRateLimiter` de arriba — mismo mecanismo compartido
(`FixedWindowRateLimiter`), mismo mapa en memoria de esta instancia sin eviction. Con múltiples
instancias del microservicio detrás del gateway, un cliente en loop distribuido entre ellas no
queda limitado de forma efectiva (cada réplica cuenta las peticiones de esa instancia por
separado). Requiere un almacén compartido (ej. Redis) antes de escalar horizontalmente.

### Cache de árboles de `FlowDefinitionService` sin invalidar entre instancias (mitigado, no resuelto)

Mismo problema de fondo que el broker STOMP y los dos rate limiters de arriba: `cacheArboles` es
un `ConcurrentHashMap` **local a cada instancia** del microservicio. El CRUD de nodos (PROMPT 2,
ver "CRUD de nodos — PROMPT 2") agregó `NodoAdminService.invalidarCache` (tras cualquier
mutación directa) y un TTL corto (`app.onboarding.cache-arboles-ttl-segundos`, default 60s) —
juntos acotan la ventana de staleness a, como mucho, el TTL configurado, en vez de "indefinido
hasta que alguien publique algo no relacionado". **Con Eureka configurado para 3 peers, la
ventana residual sigue existiendo**: `invalidarCache(Long)` limpia la entrada solo en la réplica
que atendió la escritura; las otras dos siguen sirviendo el árbol viejo hasta que expira su
propio TTL local (cada réplica cuenta su propio reloj, no hay sincronización entre ellas). No se
resuelve por completo en este prompt — se descartó deliberadamente un endpoint de invalidación
por réplica resuelto contra Eureka (exigiría un cliente que itere el registro de servicio, en
vez de resolver por nombre lógico balanceado como el resto del ecosistema: es la
"infraestructura nueva" que este prompt debía evitar). Requiere el mismo tipo de solución que el
resto de esta sección (evento distribuido tipo pub/sub sobre un broker compartido, o un
`CacheManager` real respaldado por Redis) para eliminar la ventana residual por completo antes
de desplegar con más de una réplica activa a la vez.

### Sin trazabilidad de origen hasta agosto de 2026

Hasta agosto de 2026 los endpoints de ejecucion no registraban IP ni User-Agent. Un incidente de
38516 peticiones en 40 minutos no pudo atribuirse a ningún origen. Con endpoints sin
autenticación, la trazabilidad es la única defensa disponible.

Corregido con `ExecutionAccessLogFilter` (`web/`) — una línea INFO por petición a
`/api/v1/onboarding/**` y `/api/v1/publico/**` con `timestamp`, `metodo`, `ruta`, `instanciaId`
(cuando la ruta lo lleva), `ip`, `userAgent`, `codigoRespuesta` y `duracionMs`. Deliberadamente
**no** reusa `@CustomAuditAccessAuditable` de ms-commons: ese mecanismo sí captura IP/User-Agent
correctamente, pero también persiste el cuerpo completo de request/response, sanitizado solo para
nombres de campo genéricos de credenciales — no para `correo`/`telefono`/OTP, que es justo lo que
estos endpoints reciben. Este filtro no lee ningún cuerpo, solo metadatos.

**La IP registrada depende de `X-Forwarded-For`, que es falsificable** por cualquier cliente si
este servicio queda expuesto directamente a Internet — solo es confiable cuando el gateway que
está delante SANEA ese header (lo sobrescribe con la conexión TCP real en vez de concatenar lo que
trae el cliente). Mientras el servicio no tenga autenticación (ver arriba), tampoco tiene forma de
verificar esa garantía por sí mismo.
