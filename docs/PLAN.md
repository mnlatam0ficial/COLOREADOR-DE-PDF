# Plan — Red social de fotos del mundo real

> Nombre provisional: por definir. Estado: **plan pendiente de aprobación**, sin código todavía.
> Precios de referencia a diciembre de 2026; verificar al contratar.

La app invita a fotografiar lo que tienes enfrente (a una hora sorpresa o con un tema del día) y
convierte esas fotos en estadísticas: qué es lo más fotografiado y cuántas personas capturaron algo
parecido, con rankings por colonia, ciudad, estado y país, filtrables por fecha y categoría.

---

## 1. ¿App web o Android nativo?

**Recomendación: empezar como app web instalable (PWA) y hacer el APK de Android después**, usando la
misma API HTTP.

| | App web (PWA) | Android nativo (Termux, sin Gradle ni AndroidX) |
|---|---|---|
| Alcance | Un link; Android, iPhone y PC | Solo Android; APK instalado a mano (fuera de Play Store) |
| Solo cámara, sin galería | Sí: cámara en vivo (`getUserMedia`) sin selector de archivos | Sí: Camera API |
| Aviso a hora sorpresa | Web Push (gratis). Android: sí. iPhone: solo si la agregan a la pantalla de inicio (iOS 16.4+) | Firebase Cloud Messaging necesita librerías AAR (Gradle). Alternativas: alarma local (`AlarmManager`) con la hora enviada antes, o UnifiedPush/ntfy |
| Difuminar caras en el teléfono | MediaPipe (WebAssembly) | ML Kit necesita Gradle → difuminar solo en servidor |
| Anti-trampas | Media (cámaras virtuales en PC) | Mejor (cámara real, sensores) |
| Velocidad para iterar | Alta; se actualiza para todos al instante | Más lenta; sin librerías de AndroidX |

Por qué web primero: una red social crece porque la gente comparte links; con web llegamos también a
iPhone sin escribir otra app. Toda la API queda como **peticiones HTTP simples** (Supabase REST +
funciones), así que el APK de Termux solo necesita `HttpURLConnection` y JSON.

---

## 2. Arquitectura

```
 App web (PWA)  /  APK Android
        │  HTTPS (JSON)                        │  HTTPS (foto, multipart)
        ▼                                      ▼
 Supabase                                 Worker de visión (VPS, Docker, Python)
  ├─ Auth (código por correo)              ├─ verifica token de Supabase y nonce de captura
  ├─ Postgres + PostGIS + pgvector         ├─ re-codifica la imagen (borra EXIF)
  │   + pg_cron                            ├─ difumina caras (YuNet) y placas (detector ONNX)
  ├─ REST automático (PostgREST)           ├─ huella perceptual (pHash) + embedding (CLIP ViT-B/32)
  ├─ Storage (fotos ya difuminadas)        ├─ Claude Haiku 5.5: categoría, etiquetas, moderación,
  └─ Edge Functions (captura, avisos,      │   ¿foto de pantalla?, ¿posible menor?, ¿cumple el tema?
      votos, reportes)                     └─ guarda versión difuminada + fila en Postgres
```

- **Frontend:** Vite + TypeScript + Preact (ligero; compila en Termux con Node). MapLibre GL (mapa),
  h3-js (celdas), MediaPipe Face Detector (difuminado en el teléfono).
- **Backend:** Supabase. Lógica de negocio en SQL (funciones RPC) y Edge Functions cortas.
- **Worker de visión:** Python (FastAPI) + ONNX Runtime en CPU, Pillow, imagehash. Un solo
  contenedor Docker. Modelos con licencias permisivas (evitar AGPL).
- **IA:** Claude Haiku 5.5 con salida JSON estructurada (catálogo cerrado de categorías).
- **Mapas:** teselas vectoriales de México (Protomaps, archivo PMTiles) en Cloudflare R2.
- **Avisos:** Web Push con llaves VAPID (gratis). **Correo:** Resend o similar (SMTP propio).
- **Hosting web:** Cloudflare Pages (gratis). **Anti-bots:** Cloudflare Turnstile (gratis).

**Nunca se guarda la foto original sin difuminar**: el worker procesa en memoria y solo persiste la
versión difuminada (WebP 1280 px + miniatura 400 px).

### Estructura del repositorio

```
web/        app web (PWA)
supabase/   migraciones SQL, políticas RLS, funciones RPC, Edge Functions, datos semilla
worker/     servicio de visión (Python, Docker)
android/    cliente nativo para Termux (fase 6)
docs/       plan, API HTTP, aviso de privacidad, reglas de la comunidad
```

### API HTTP (la misma para web y APK)

Todas llevan `apikey: <anon>` y `Authorization: Bearer <token del usuario>`.

| Acción | Petición |
|---|---|
| Pedir código por correo | `POST /auth/v1/otp` |
| Entrar con el código | `POST /auth/v1/verify` |
| Renovar sesión | `POST /auth/v1/token?grant_type=refresh_token` |
| Reto de hoy | `GET /rest/v1/rpc/reto_de_hoy` |
| Abrir cámara (pide nonce) | `POST /functions/v1/iniciar-captura` |
| Subir foto | `POST https://vision.<dominio>/v1/fotos` (multipart: imagen, nonce, celda H3) |
| Resultado de mi foto | `GET /rest/v1/rpc/resultado_foto?foto_id=…` |
| Rankings | `GET /rest/v1/rpc/ranking?nivel=ciudad&zona=…&desde=…&hasta=…&categoria=…` |
| Mapa de calor | `GET /rest/v1/rpc/mapa_calor?desde=…&hasta=…&categoria=…&res=…` |
| Encuestas | `GET /rest/v1/encuestas_activas`, `POST /rest/v1/votos`, `POST /functions/v1/crear-encuesta` |
| Reportar | `POST /rest/v1/reportes` |
| Mis datos / borrar cuenta | `POST /functions/v1/exportar-mis-datos`, `POST /functions/v1/borrar-cuenta` |

---

## 3. Pantallas (v1)

1. **Bienvenida / Entrar** — correo + código de 6 dígitos (Google opcional).
2. **Alta** — nombre de usuario, fecha de nacimiento (solo 18+ en v1), aceptar aviso de privacidad,
   términos y reglas; permisos de cámara, ubicación aproximada y notificaciones; en iPhone, guía para
   "Agregar a inicio".
3. **Hoy (inicio)** — estado del reto: esperando / ¡ahora! con cuenta regresiva / ya participaste /
   tarde; tema del día si existe; tu resultado de hoy; accesos a rankings, mapa y encuestas.
4. **Cámara del reto** — visor en vivo, cuenta regresiva, cambio frontal/trasera, disparar, revisar,
   una sola repetición, enviar. Sin botón de galería.
5. **Procesando → Resultado** — "Eres el #348 en fotografiar un atardecer hoy en CDMX", desglose
   (#12 en tu colonia · #348 en tu ciudad · #1,204 en el país), "57 personas capturaron algo
   parecido", carrusel de fotos parecidas, corregir categoría (entre 3 sugerencias), visibilidad
   (pública / solo estadísticas), compartir tarjeta.
6. **Rankings** — filtros de zona (colonia, ciudad, estado, país), periodo (hoy, semana, mes, rango
   de fechas) y categoría; lista de lo más fotografiado con número de personas. **Detalle de
   categoría:** conteo, evolución por día, fotos públicas, botón "ver en el mapa".
7. **Mapa de calor** — hexágonos coloreados por intensidad, filtros de fecha y categoría; al tocar un
   hexágono: conteo y categorías principales (nunca fotos ubicadas individualmente).
8. **Encuestas** — lista de encuestas de tu zona; votar; ver resultados; crear: "¿cuál está mejor?"
   (2 a 4 fotos públicas) y "el mejor ___ de tu zona" (fase de nominaciones → fase de votación).
9. **Perfil propio** — avatar, nombre, zona visible opcional (colonia, ciudad o nada), tus fotos en
   cuadrícula o calendario, estadísticas personales.
10. **Perfil de otra persona** — solo sus fotos públicas; reportar y bloquear.
11. **Ajustes y privacidad** — notificaciones, visibilidad por defecto, zona visible, descargar mis
    datos, borrar cuenta, aviso de privacidad, términos, reglas.
12. **Reportar** (hoja emergente) — motivo + detalle.
13. **Panel de moderación** (solo admins) — cola de reportes y fotos marcadas por la IA, acciones
    (aprobar, ocultar, eliminar, suspender), programar retos y temas del día.

---

## 4. Base de datos (Postgres en Supabase)

Extensiones: `postgis` (polígonos de zonas), `vector` (pgvector), `pg_cron`, `pg_net`.

```
perfiles            id (= auth.users), usuario (único), nombre, avatar, es_mayor_edad,
                    zona_visible [colonia|ciudad|ninguna], visibilidad_default [publica|solo_estadisticas],
                    rol [usuario|mod|admin], estado [activa|suspendida], creado
consentimientos     usuario_id, documento, version, aceptado_en
zonas               id, nivel [pais|estado|ciudad|colonia], nombre, padre_id, clave_oficial,
                    geom MULTIPOLYGON  (solo servidor)
celdas_zona         h3_r8 (PK), colonia_id, ciudad_id, estado_id, pais_id   (caché celda → zonas)
categorias          id, slug, nombre, grupo, icono, activa
retos               id, fecha, dispara_en (secreto hasta esa hora), ventana_min, tema_texto,
                    tema_categoria_id
capturas            id, usuario_id, reto_id, nonce, abierta_en, expira_en, usada
fotos               id, usuario_id, reto_id, capturada_en (hora del servidor), fecha_local, tarde,
                    colonia_id, ciudad_id, estado_id, pais_id, h3_r7,
                    ruta, ruta_miniatura, ancho, alto,
                    phash (bigint), embedding vector(512),
                    categoria_id, confianza, alternativas, etiquetas text[], descripcion, cumple_tema,
                    visibilidad [publica|solo_estadisticas|privada],
                    estado [procesando|publicada|en_revision|rechazada|eliminada],
                    banderas jsonb, grupo_id, creada
grupos_parecidos    id, fecha, categoria_id, centroide vector(512), personas, foto_representativa
conteo_diario       (fecha, nivel, zona_id, categoria_id) PK, fotos, personas
calor_diario        (fecha, h3_r7, categoria_id) PK, h3_r6, h3_r5, fotos, personas
encuestas           id, autor_id, tipo [versus|mejor_de_zona], pregunta, categoria_id, zona_id,
                    fase [nominacion|votacion|cerrada], abre, cierra
opciones_encuesta   id, encuesta_id, foto_id, nominada_por
votos               (encuesta_id, usuario_id) PK, opcion_id
reportes            id, autor_id, tipo_objetivo, objetivo_id, motivo, detalle, estado, resuelto_por, creado
acciones_moderacion id, tipo_objetivo, objetivo_id, accion, hecha_por (ia | usuario), motivo, creada
suscripciones_push  usuario_id, plataforma [web|android], endpoint, claves, creada
bloqueos            (usuario_id, bloqueado_id) PK
```

Reglas de seguridad:
- RLS en todas las tablas. Las fotos de otros solo se leen si `visibilidad = publica` y
  `estado = publicada`, a través de una vista `fotos_publicas` **sin** embedding, pHash, celda ni
  banderas.
- Storage privado; fotos públicas servidas con URLs firmadas y caché.
- Índices: `fotos (fecha_local, ciudad_id, categoria_id, capturada_en)`, `fotos (usuario_id, creada)`,
  HNSW sobre `grupos_parecidos.centroide`.
- Rankings de semana/mes: vistas materializadas que `pg_cron` refresca cada 10 minutos.

---

## 5. ¿Cuándo dos fotos son "parecidas"?

Tres niveles, cada uno con un uso distinto:

1. **Misma categoría → rankings y "eres el #348".**
   Claude Haiku elige la categoría de un **catálogo fijo** (~120 categorías en ~12 grupos: cielo y
   clima, naturaleza, animales, comida, ciudad, transporte, personas y eventos, arte, objetos…).
   Catálogo cerrado = rankings estables y comparables. La persona puede corregir entre 3 sugerencias.
   **El número:** 1 + fotos publicadas de esa categoría, en esa zona, ese día, tomadas antes que la tuya
   (hora del servidor). Se calcula para cada nivel de zona.

2. **"Algo parecido" → "57 personas capturaron algo parecido".**
   Embedding CLIP de 512 dimensiones. Agrupamiento en línea por día: cada foto nueva busca el grupo
   más cercano del día (índice HNSW); si la similitud coseno ≥ umbral (inicial 0.85) y la categoría
   coincide, se une y se actualiza el centroide; si no, crea un grupo nuevo. Así "atardecer con
   palmeras" y "atardecer entre edificios" quedan en grupos distintos dentro de la misma categoría.
   El umbral se calibra en la beta con ~300 pares etiquetados a mano.

3. **Casi idéntica → trampa.**
   pHash con distancia Hamming ≤ 6 (de 64 bits) o similitud ≥ 0.97 contra tus fotos de los últimos
   90 días y las de todos de los últimos 7 días → se rechaza como "foto repetida".

Salida JSON de Claude Haiku por foto:

```json
{
  "categoria": "atardecer",
  "alternativas": ["cielo_nubes", "paisaje_urbano"],
  "etiquetas": ["palmeras", "naranja", "edificios"],
  "descripcion": "Atardecer naranja detrás de edificios",
  "cumple_tema": true,
  "riesgos": {"desnudez": "no", "violencia": "no", "armas": "no", "drogas": "no", "odio": "no", "autolesion": "no"},
  "hay_caras": false,
  "posible_menor": false,
  "placas_visibles": false,
  "datos_personales_visibles": false,
  "foto_de_pantalla": "no",
  "calidad": "ok"
}
```

---

## 6. Zonas

**Ubicación aproximada, nunca exacta ni en vivo:**
1. El teléfono lee la ubicación **una sola vez**, al disparar, con precisión baja.
2. La convierte en el propio teléfono a una celda hexagonal **H3 resolución 8** (~0.7 km², lado
   ~460 m) y **solo envía la celda**. Las coordenadas nunca salen del teléfono.
3. El servidor busca la celda en `celdas_zona` (si es nueva, la calcula con PostGIS usando el centro
   de la celda) → colonia, ciudad, estado, país.
4. En la foto se guardan esas zonas y la celda grande **H3 resolución 7** (~5 km²) para el mapa de
   calor. La celda chica se descarta.

**Jerarquía y fuentes:**
- **País y estado:** Marco Geoestadístico del INEGI.
- **Ciudad:** zona metropolitana (lista oficial de metrópolis INEGI/CONAPO) cuando el municipio
  pertenece a una; si no, el municipio. (Decisión pendiente; ver sección 11.)
- **Colonia:** polígonos de datos abiertos (p. ej. colonias de la CDMX) y OpenStreetMap. Donde no
  existan, "zona" = hexágono H3 res 7 con el nombre del lugar más cercano ("Zona Centro, Tlaquepaque").
- Una foto cerca del límite puede contar para la colonia vecina: es el costo aceptado de no usar
  la ubicación exacta.

**Protección por baja densidad:**
- Mapa de calor: solo hexágonos con ≥ 3 personas distintas; al alejar el zoom se agrupan en
  resoluciones 6 y 5.
- Si una colonia tiene pocas personas activas, sus fotos públicas muestran solo la ciudad.
- Públicamente la hora de la foto se muestra como "hoy" / fecha, no al minuto.

---

## 7. Privacidad y seguridad (obligatorio)

- **EXIF:** la foto se genera desde un `canvas` (sin metadatos) y el worker re-codifica todo de nuevo.
- **Caras:** se difuminan en el teléfono (MediaPipe) y otra vez en el servidor (YuNet); también la
  cara de quien toma la foto. **Placas:** detector en el servidor. Si Haiku ve caras o placas que los
  detectores no marcaron → la foto queda como "solo estadísticas" o va a revisión.
- **Menores:** v1 solo para mayores de 18 (fecha de nacimiento + términos). Si Haiku detecta un
  posible menor, la foto **nunca** se publica (cuenta solo para estadísticas, caras difuminadas).
  Documentos o pantallas con datos personales → solo estadísticas.
- **Moderación con IA:** Haiku revisa cada foto y cada texto (preguntas de encuestas, nombres de
  usuario). "Sí" → rechazada; "dudoso" → en revisión (oculta hasta que un moderador decida).
- **Reportes:** cualquier persona reporta fotos, encuestas o usuarios. 3 reportes de personas
  distintas ocultan el contenido hasta revisión. Sistema de avisos → suspensión.
- **Sin comentarios en v1** para reducir la carga de moderación.
- **Aviso de privacidad para México:** integral y simplificado, conforme a la LFPDPPP (ley nueva de
  marzo de 2025): responsable, datos que se recaban, finalidades, transferencias (servidores fuera
  de México: Supabase y Anthropic como encargados), derechos ARCO y cómo ejercerlos, cambios al aviso.
  Registro de consentimiento con versión. Debe revisarlo un abogado antes del lanzamiento.
- **Derechos ARCO en la app:** descargar mis datos (JSON + fotos) y borrar cuenta (borrado en cascada).
- **Retención:** fotos hasta que la persona las borre; bitácoras técnicas 90 días.

### Detectar trampas

- **Solo cámara en vivo**, sin selector de archivos. El reto solo se responde desde celular.
- **Nonce de captura:** al abrir la cámara el servidor entrega un token que caduca al cerrar la
  ventana (+2 min de gracia); la subida sin token válido se rechaza. Una foto de reto por día.
- **Fotos repetidas:** pHash + embedding (sección 5).
- **Fotos de una pantalla:** Haiku (`foto_de_pantalla`) + detector de moiré (FFT) en el worker.
- **Ubicación imposible:** velocidad entre fotos consecutivas, país del IP vs. país de la celda →
  "ubicación dudosa" y no cuenta en rankings.
- **Cuentas múltiples:** verificación de correo, Turnstile al registrarse, límites por IP. Los
  rankings cuentan personas distintas, no fotos.

---

## 8. El reto del día

- `pg_cron` elige cada noche una hora aleatoria para el día siguiente (p. ej. entre 10:00 y 20:00,
  hora del Centro) y la guarda en secreto.
- **Misma hora para todo el país** (habilita después "mismo momento").
- A esa hora una Edge Function manda los Web Push en lotes. Ventana de 5 minutos; después se puede
  subir "tarde" (con etiqueta).
- Tema del día opcional ("algo rojo", "tu desayuno"); Haiku marca si se cumple.
- Pico de carga: con 10,000 usuarios llegan ~5,000 fotos en 5–10 minutos. El worker usa una cola; el
  resultado puede tardar 1–3 minutos en ese momento. El "#N" se basa en la hora de captura, así que la
  cola no cambia el orden.

---

## 9. Costo mensual estimado (USD)

Supuestos: "usuarios" = personas activas al mes; la mitad participa cada día (~15 fotos por usuario al
mes); imagen reducida a ~1024 px para la IA.

**IA por foto (Claude Haiku 5.5: US$0.10 por millón de tokens de entrada, US$0.50 de salida):**
~1,400 tokens de imagen + instrucciones en caché + ~600 de salida ≈ **US$0.0005**; con margen para
reintentos y moderación de textos, US$0.0005–0.001.

| | 100 usuarios | 1,000 usuarios | 10,000 usuarios |
|---|---|---|---|
| Fotos al mes | 1,500 | 15,000 | 150,000 |
| IA (Claude Haiku 5.5) | ~$2 | ~$10–20 | ~$100–200 |
| Supabase | $0 (gratis) o $25 (Pro) | $25 (Pro) | $45–90 (Pro + cómputo mayor + excedentes de almacenamiento/tráfico) |
| Worker de visión (VPS 4 vCPU / 8 GB) | ~$10–12 | ~$10–12 | ~$25–40 (8 vCPU o 2 servidores por el pico) |
| Correo (códigos de acceso) | $0 | $0 | ~$20 |
| Mapas, hosting web, avisos | $0 | $0–2 | ~$5 |
| Dominio | ~$1 | ~$1 | ~$1 |
| **Total aproximado** | **~$15 (Supabase gratis) – $40 (Pro)** | **~$50–60** | **~$200–350** |

Notas:
- El plan gratis de Supabase sirve para desarrollo y beta cerrada: se pausa tras una semana sin uso y
  no tiene respaldos. Para el lanzamiento público, Pro (US$25, incluye 250 GB de tráfico, 100 GB de
  archivos, 100,000 usuarios activos y crédito de cómputo para la instancia Micro).
- Almacenamiento: ~175 KB por foto (WebP + miniatura) → con 10,000 usuarios ~26 GB nuevos al mes.
  Si el tráfico de fotos crece mucho, mover las fotos a Cloudflare R2 (sin cobro por descarga).
- Ahorro posible a 10,000 usuarios: clasificar con CLIP en el worker (gratis) y llamar a Haiku solo
  para moderación y casos dudosos → IA ~US$30–60.
- VPS de referencia: Hetzner CAX21 / CX33 (~€8.50–10.50 al mes tras el ajuste de junio de 2026).

---

## 10. Fases

| Fase | Contenido | Duración aprox. |
|---|---|---|
| 0. Preparación | Cuentas (Supabase, Anthropic, VPS, Cloudflare), esquema base, carga de zonas (INEGI, metrópolis, colonias), catálogo de categorías, borrador de aviso de privacidad y reglas | 1 semana |
| 1. Cuenta + foto | Alta, perfil, cámara sin galería, worker (EXIF, caras, placas, pHash, CLIP) + Haiku, guardar, resultado "#N" básico | 2–3 semanas |
| 2. Reto del día | Hora sorpresa, Web Push, ventana, nonce, tema del día, anti-trampas (repetidas, pantalla, tarde) | 1–2 semanas |
| 3. Estadísticas | Rankings con filtros, grupos de fotos parecidas, mapa de calor con k-anonimato | 2 semanas |
| 4. Comunidad y seguridad | Encuestas, reportes, bloqueos, panel de moderación, descargar/borrar datos, aviso final | 2 semanas |
| 5. Beta cerrada | ~100 personas en 1–2 ciudades; calibrar umbrales, catálogo y carga; lanzamiento público | 2–4 semanas |
| 6. Android | APK compilado en Termux sin Gradle (WebView o nativo ligero + Camera API + `AlarmManager`), misma API HTTP | 2–3 semanas |

**Para después**, en este orden (cada bloque reutiliza datos del anterior):
1. Rachas y retos semanales.
2. Álbum de colección con rareza (categorías poco fotografiadas en tu zona) e insignia de "descubridor"
   (primera persona en fotografiar algo en una zona).
3. Tendencias reales (categorías que suben vs. su promedio) y "mismo momento".
4. Competencias entre colonias o ciudades.
5. "Adivina dónde es" y time-lapse colectivo de un lugar (requiere aceptación explícita).
6. Reportes de la colonia (baches, basura, alumbrado) y mapa de precios por zona.
7. Retos patrocinados y estadísticas anónimas para negocios (solo agregados con k-anonimato).

---

## 11. Decisiones pendientes

1. ¿Solo México al inicio? (recomendado: sí)
2. ¿Solo mayores de 18 en v1? (recomendado: sí)
3. ¿"Ciudad" = zona metropolitana (CDMX + municipios conurbados) o solo municipio/alcaldía?
4. ¿Misma hora sorpresa en todo el país y ventana de 5 minutos?
5. Nombre de la app y dominio.
6. Cuentas a nombre del proyecto: Supabase, Anthropic, VPS, Cloudflare. Las llaves se configuran como
   secretos del entorno, nunca en el chat ni en el repositorio.
