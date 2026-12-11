# Guía del código de Catálogo MN 1.4

Para qué sirve cada parte, en palabras simples. Para **usar** la app lee `LEEME.txt`; para ver **qué se corrigió**
en la 1.4 lee `CAMBIOS_1.4.md`.

---

## 1. Qué es esto, en 5 líneas

- Una app de Android hecha a mano en **Java**, sin Gradle y sin AndroidX: se compila en Termux con `build_termux.sh`.
- Guarda tu catálogo (productos, fotos, precios) **solo en tu celular**, en una base de datos SQLite.
- Arma el **catálogo en PDF**, la **lista de precios** y **tarjetas** para mandarlos por WhatsApp.
- Usa una **IA** (Claude, ChatGPT o Gemini, con tu clave) para catalogar las fotos: nombre, ficha técnica y nivel.
- **Luis Agent** la puede manejar con enlaces (`https://catalogomn.invalid/...`) y leer tus precios.

---

## 2. Palabras raras que vas a ver

| Palabra | Qué es |
|---|---|
| **Activity** | Una pantalla. `MainActivity` es Inicio, `AjustesActivity` es Ajustes, etc. |
| **AndroidManifest.xml** | La "credencial" de la app: su nombre, sus pantallas, sus permisos y sus "puertas" para otras apps. |
| **Provider** (`ArchivosProvider`, `PreciosProvider`) | Una puerta controlada para que **otra app** lea algo tuyo: WhatsApp lee el PDF, Luis Agent lee los precios. Solo abre lo que el código permite. |
| **Intent** | El "mensaje" con el que Android abre una pantalla o una app (cámara, WhatsApp, Luis Agent). |
| **Permiso** | Lo que Android te pregunta. Esta app solo pide internet y, en Android 9, escribir en Descargas. |
| **SQLite / `catalogo.db`** | La base de datos dentro del celular donde viven tus productos. |
| **SharedPreferences** | Un archivito donde Android guarda los ajustes (`ajustes.xml`). |
| **JSON** | Texto con datos ordenados (`{"nombre":"Nike","precio":1500}`). Lo usan los respaldos y las IAs. |
| **Hilo** (thread) | Un trabajador aparte. El trabajo pesado (PDF, fotos, IA) va en hilos para que la pantalla no se trabe. |
| **API / clave de API** | La "dirección" y la "contraseña" para usar la IA de Anthropic, OpenAI o Google. Cobran por uso (Gemini trae uso gratis). |
| **Modelo** | La versión de la IA: `claude-haiku-5-5`, `gpt-6-luna`, `gemini-3.8-flash`. |
| **Keystore / llave / firma** | El archivo con el que se firma el APK. Android solo deja **actualizar** una app firmada con la **misma** llave. |
| **minSdk 28 / targetSdk 33** | Funciona desde Android 9; está hecha siguiendo las reglas de Android 13. |
| **DEX** | El código Java convertido al formato que entiende Android. |
| **XObject** | Así se llaman las fotos dentro de un PDF. |

---

## 3. Cómo se arma el APK (`build_termux.sh`)

| Paso | Herramienta | Qué hace |
|---|---|---|
| 0 | — | Revisa que tengas `aapt2`, `javac`, `jar`, `d8`, `zip`, `unzip`, `apksigner`, el `android.jar` y la llave. |
| 1 | `aapt2 compile` | Prepara los recursos (`res/`: ícono, nombre de la app, colores). |
| 2 | `aapt2 link` | Junta manifest + recursos + `assets/` en `base.apk` y genera `R.java` (los números de cada recurso). |
| 3 | `javac --release 11 -parameters` | Compila los `.java` a `.class`. `-parameters` es necesario con Java 21. |
| 4 | `d8` | Convierte los `.class` a `classes.dex` (lo que corre Android). |
| 5 | `zip` + `zipalign` | Mete `classes.dex` al APK y lo alinea. Si no tienes `zipalign` también funciona. |
| 6 | `apksigner` | Lo firma (v1 + v2 + v3) y lo verifica. Lo copia a Descargas. |

La llave: usa la de Luis Agent (`~/.luis_agent/luis_agent.keystore`) si existe; si no, crea una en
`~/.catalogos_mn/`. **Respáldala**: si la pierdes, para actualizar tendrías que desinstalar (y eso borra los datos).

---

## 4. Las carpetas del proyecto

```
CatalogoMN/
├── AndroidManifest.xml     credencial de la app: pantallas, permisos, proveedores
├── build_termux.sh         compila todo en Termux
├── LEEME.txt               cómo se usa la app
├── GUIA_DEL_CODIGO.md      este archivo
├── CAMBIOS_1.4.md          qué se corrigió en la 1.4
├── assets/logo_portada.png el logo de fábrica de la portada del PDF
├── res/                    ícono (mipmap-*), nombre "Catálogo MN" y colores (values/)
└── java/com/mnlatam/catalogosmn/   todo el código (44 archivos)
```

---

## 5. Cada archivo Java, por grupos

### Pantallas (lo que ves)

| Archivo | Para qué sirve |
|---|---|
| `MainActivity` | **Inicio**: tu catálogo, buscar, filtrar por categoría, los avisos ("N fotos esperan su precio", "Artículos de tu PDF por revisar") y los botones de cámara y Mandar. Al abrir revisa si toca el respaldo semanal. |
| `CapturaActivity` | **Agregar con fotos**: recibe fotos de la cámara, de la galería o compartidas desde otra app; la IA las cataloga y tú revisas y guardas. |
| `ProductoActivity` | **Un producto**: fotos (portada, mover, quitar), nombre, precio, categoría, nivel, disponible, descripción y ficha técnica. "Investigar con la IA" y "Mandar con sus N fotos". Se guarda solo. |
| `ImportarActivity` | **Importar de un PDF**: eliges el PDF, ves la revisión, quitas o corriges artículos y los agregas. |
| `PreciosActivity` | **Precios automáticos**: tu precio por nivel y por categoría, los rangos de cada nivel, "precios sugeridos", "Investigar mi catálogo" y "Usar mis reglas en todo el catálogo". |
| `AjustesActivity` | **Ajustes**: tu negocio, estilo del PDF, respaldo semanal, la IA (clave y prueba), Luis Agent, respaldar/restaurar y "Volver a los ajustes recomendados". |
| `AgenteActivity` | La pantalla que abre **Luis Agent** con un enlace. Contesta en letra grande para que él la lea y **pide confirmar** todo lo que cambia algo. |
| `MandarHoja` | La hoja que sube desde abajo para **mandar por WhatsApp**: catálogo completo, lista de precios o tarjetas; por categoría y "solo disponibles". |
| `Base` | Lo que comparten todas las pantallas: permisos, abrir cámara o galería, avisos y diálogos. |
| `Ui`, `Icono` | El diseño: colores, letras, botones, tarjetas, interruptores, e íconos dibujados con líneas (sin imágenes). |

### La IA (catalogar fotos y PDFs)

| Archivo | Para qué sirve |
|---|---|
| `IaNube` | Decide a cuál IA preguntarle (la que elegiste en Ajustes), reconoce la IA por cómo empieza la clave (`sk-ant-` Claude, `sk-` ChatGPT, `AIza` Gemini) y sabe distinguir "la búsqueda en internet no está permitida". |
| `Claude` | Habla con Claude (Anthropic). Usa la búsqueda en internet que le toca al modelo, sigue cuando una búsqueda larga se pausa y cambia de modelo si el guardado ya no existe. |
| `ChatGpt` | Habla con ChatGPT (OpenAI). Con búsqueda usa la "Responses API"; sin búsqueda, "chat/completions". |
| `Gemini` | Habla con Gemini (Google). Aquí también vive `Falla`, el tipo de error común de las tres. |
| `Red` | Hace las llamadas por internet (sin librerías) y reintenta 3 veces (1.5 s, 3 s, 6 s) si no hay red o el servicio está saturado. Si es la clave o falta saldo, no reintenta. |
| `Catalogador` | Las **instrucciones** que se le dan a la IA ("eres catalogadora de museo…") y la **limpieza** de lo que contesta: arma el JSON y quita precios o palabras de venta si se cuelan. |
| `Ficha` | La ficha técnica de un artículo: marca, modelo, variante, medida, código, material, año, hecho en, inscripciones. |
| `Ia` | Aplica la IA a las **fotos nuevas**: de 6 en 6 (si investiga en internet) o de 10 en 10, junta las fotos del mismo artículo, pone nombre, ficha y nivel, y el precio con tus reglas. |
| `InvestigarCatalogo` | "Investigar mi catálogo": llena la ficha y el nivel de lo que ya tenías, en su propio hilo. No cambia nombres ni precios escritos a mano. |

### Hacer PDFs e imágenes

| Archivo | Para qué sirve |
|---|---|
| `PdfWriter` | Escritor de PDF propio (sin librerías): texto en Helvetica con acentos y ñ, fotos JPEG tal cual, enlaces "Pídelo por WhatsApp" y los datos escondidos para importar. |
| `Helvetica` | El ancho de cada letra, para medir, centrar y partir renglones en el PDF. |
| `CatalogoPdf` | El **diseño** del catálogo (portada + una hoja por producto con su ficha) y de la lista de precios. Si una foto está dañada pone "Sin foto". |
| `Tarjetas` | Una imagen 1080×1350 por producto, para chats y estados. |
| `Fotos` | Guarda cada foto en 3 tamaños (1600, 1000 y 400 px), la endereza según la cámara (EXIF), la achica y la muestra rápido (con caché). |

### Leer PDFs (Importar)

| Archivo | Para qué sirve |
|---|---|
| `PdfLector` | Lector de PDF propio: saca los textos con su lugar y tamaño, y las fotos con dónde se dibujaron. Aguanta PDFs dañados (se probó con 1,600 PDFs rotos a propósito). |
| `Glifos` | Tablas para convertir las letras de las fuentes de un PDF a letras normales (á, ñ, €…). |
| `ImportarPdf` | Reconoce los artículos según el tipo de PDF (versión web, esta app, lista de precios u otra tienda), revisa que las fotos sean las de cada producto y arma lo que se le pide a la IA. |
| `PaginasPdf` | Dibuja una hoja del PDF con el lector de Android: completa para que la IA la vea, o un recorte cuando una foto no se puede copiar tal cual. |
| `Importacion` | El trabajo de importar en su propio hilo (sigue aunque salgas de la pantalla) y la revisión guardada. |

### Tus datos

| Archivo | Para qué sirve |
|---|---|
| `Db` | La base de datos `catalogo.db`: productos y sus fotos (crear, leer, cambiar, borrar, aplicar reglas de precio). |
| `Producto` | Cómo es un producto: nombre, precio, moneda, categoría, nivel, disponible, descripción, ficha y fotos. |
| `Ajustes` | Todos los ajustes guardados y sus **valores de fábrica** (sección 8), qué viaja en el respaldo y "Volver a los ajustes recomendados". |
| `ReglasPrecio` | Tus reglas de precio: precio por nivel, por categoría y por categoría + nivel; los rangos; el precio sugerido. |
| `Precios` | Leer y escribir precios ("1,500", "$1.500", "1500.50 MXN"). |
| `Respaldo` | Hace el `.zip` (datos + fotos), el respaldo semanal y restaura `.zip` o el `.json` de la versión web. |
| `RespaldoDatos` | El formato de los respaldos (`catalogo.json` y el `.json` web con fotos en base64). |
| `Json` | Leer y escribir JSON sin librerías, poco a poco ("streaming") para que los respaldos grandes no llenen la memoria. |
| `Textos` | Utilidades: fechas en español, números de WhatsApp, búsquedas sin acentos, nombres de archivo. |
| `Tareas` | Los trabajadores en segundo plano (3 para trabajo general y 3 para fotos) y el regreso a la pantalla. Atrapa los errores para que la app no se cierre. |

### Compartir y Luis Agent

| Archivo | Para qué sirve |
|---|---|
| `Compartir` | Mandar a WhatsApp Business (o WhatsApp), guardar en Descargas y abrir archivos. |
| `ArchivosProvider` | La puerta para que WhatsApp lea tus PDFs y la cámara deje la foto nueva. Solo abre 3 carpetas y solo deja escribir en la de la cámara. Borra lo compartido de hace más de 2 días. |
| `PreciosProvider` | La puerta para que Luis Agent **lea** tus productos y precios. Solo la pueden usar apps firmadas con tu misma llave, y se apaga en Ajustes ("Leer precios directo"). |
| `LuisAgent` | Pasarle tus precios a su Lista de precios (CSV), abrirlo y la frase "Recuerda que…" para enseñarle. |
| `Comandos` | Entiende los enlaces de Luis Agent (`buscar`, `ver`, `pendientes`, `cambiar`, `borrar`, `mandar`, `investigar`, `importar`, `sincronizar`, `respaldo`, `ayuda`…) y arma el plan de cambios que tú confirmas. |

---

## 6. Cómo fluye todo (recorridos)

**Tomar fotos → producto**
`MainActivity` (botón cámara) → `CapturaActivity` → `Base.abrirCamara` → la cámara deja la foto en la carpeta
`camara` (por `ArchivosProvider`) → `Fotos.importar` la copia a `fotos/` y borra la temporal → `Ia.analizar` →
`IaNube` → `Claude`, `ChatGpt` o `Gemini` (con `Red`) → `Catalogador` limpia la respuesta → `ReglasPrecio` pone el
precio → `Db` lo guarda.

**Mandar el catálogo**
`MandarHoja` → (precios "auto" al día con tus reglas) → `Fotos.paraPdf` / `paraMini` → `CatalogoPdf` → `PdfWriter`
→ `Compartir.mandar` → WhatsApp lee el PDF por `ArchivosProvider`.

**Importar un PDF**
`ImportarActivity` → `Importacion` (hilo propio) → `PdfLector` lee las hojas → `ImportarPdf` reconoce los artículos
(si es un PDF de esta app, usa los datos escondidos y revisa las fotos) → si es de otra tienda, `PaginasPdf` + la IA
leen las hojas → tú revisas → "Agregar" los pasa a `Db`.

**Luis Agent cambia un precio**
Luis Agent abre `https://catalogomn.invalid/cambiar?q=nike&sumar=100` → `AgenteActivity` → `Comandos` arma el plan
→ te enseña "Revisa N cambios" → solo si tocas **Aplicar** se guarda en `Db`.

**Respaldo y restaurar**
`AjustesActivity` → `Respaldo` arma el `.zip` (`RespaldoDatos` + fotos + logo + ajustes) → `Compartir` lo guarda en
Descargas. Restaurar hace primero una copia de lo que tienes y luego carga el respaldo.

---

## 7. Dónde guarda la app tus cosas (en el celular)

Todo en la carpeta privada de la app (otras apps no la pueden leer):

| Dónde | Qué |
|---|---|
| `databases/catalogo.db` | Tus productos (SQLite). |
| `files/fotos/` | Fotos grandes (1600 px). |
| `files/medianas/` | Fotos para el PDF (1000 px). |
| `files/miniaturas/` | Fotos chiquitas para las listas (400 px). |
| `files/logo.jpg` | Tu logo. |
| `files/importar/` | La revisión de "Importar de un PDF" que está a medias. |
| `shared_prefs/ajustes.xml` | Tus ajustes, **incluidas tus claves de IA**. |
| `cache/compartir/`, `cache/camara/` | Archivos temporales (se borran solos). |

Fuera de la app: los respaldos `.zip` (y los PDF si eliges "Guardar") quedan en **Descargas**.
**Ojo:** el respaldo lleva tus claves de IA; no lo compartas con otras personas.

---

## 8. Ajustes: cómo vienen de fábrica

Todo se puede cambiar. "Volver a los ajustes recomendados" (Ajustes → Tus datos) regresa los marcados con ✱.

| Ajuste | De fábrica | Dónde se cambia | Qué hace |
|---|---|---|---|
| Nombre del negocio | `MN LATAM` | Ajustes → tu negocio | Sale en la portada (la primera palabra en rojo). |
| WhatsApp | vacío | Ajustes → tu negocio | Para el botón "Pídelo por WhatsApp" del PDF. **Con lada** (52 México). |
| Descripción de la portada | vacía | Ajustes → tu negocio | Texto debajo del nombre en la portada. |
| Moneda de productos nuevos | MXN | Ajustes → tu negocio | MXN o USD. |
| Mensaje al mandar el PDF | "Hola, te comparto nuestro catálogo" | Ajustes → tu negocio | Texto que acompaña al PDF en WhatsApp. |
| Logo | el de `assets/logo_portada.png` | Ajustes → tu negocio | Va en la portada del PDF. |
| ✱ Estilo del PDF | Negro premium | Ajustes → Estilo | Negro premium o Rojo. |
| ✱ Respaldo cada semana | **Prendido** | Ajustes → Automático | Al abrir la app, si ya pasó una semana, deja un `.zip` en Descargas y borra el automático anterior. |
| IA | Claude (si pegas una clave de Gemini o ChatGPT, se usa esa) | Ajustes → Inteligencia artificial | Quién cataloga las fotos. |
| Modelo de la IA | automático: `claude-haiku-5-5`, `gpt-6-luna` o `gemini-3.8-flash` | (solo) | Si tu cuenta no tiene ese modelo, elige otro sola. |
| ✱ Investigar en internet | **Prendido** | Ajustes → Inteligencia artificial | La IA confirma cada artículo en internet (más exacto; Claude y ChatGPT cobran centavos por búsqueda). |
| Precios automáticos | **Prendidos**, pero **sin precios** | Ajustes → Precios automáticos | No hacen nada hasta que pongas tus precios (o toques "Llenar los niveles vacíos con precios sugeridos"). |
| Rangos de los niveles | 500 · 1,500 · 3,000 · 6,000 | Precios automáticos → Cambiar los rangos | En cuánto se consigue el artículo en internet. |
| ✱ Leer precios directo (Luis Agent) | **Prendido** | Ajustes → Luis Agent | Solo apps firmadas con tu misma llave. |
| ✱ Mandar: qué | Catálogo completo | La hoja Mandar | Se recuerda lo último que elegiste. |
| ✱ Mandar: solo disponibles | **Prendido** | La hoja Mandar | Los agotados no salen en el PDF. |

**¿Por qué los precios no vienen puestos?** Porque son decisión tuya: un precio automático equivocado le llegaría a
tus clientes en el PDF. Para no empezar en blanco está el botón de **precios sugeridos** (la mitad de cada rango:
250 · 1,000 · 2,300 · 4,500 · 7,500), que pregunta antes y no toca los niveles que ya tienen precio.

---

## 9. Si quieres cambiar algo, dónde tocar

| Quiero… | Archivo y lugar |
|---|---|
| Otro modelo de IA de fábrica | `MODELO` en `Claude.java`, `ChatGpt.java` o `Gemini.java`. |
| Otros valores de fábrica de los ajustes | Los métodos de `Ajustes.java` (por ejemplo `respaldoSemanal()` → `p.getBoolean(RESPALDO_SEMANAL, true)`). |
| Otros rangos de nivel de fábrica | `RANGOS_INICIALES` en `ReglasPrecio.java`. |
| Otro nombre de negocio de fábrica | `negocio()` en `Ajustes.java`. |
| Otros colores de la app | `Ui.java` (constantes `FONDO`, `ROJO`, `TEXTO`…). |
| Otros colores o letras del PDF | `CatalogoPdf.java` (clase `Estilo`). |
| Lo que se le pide a la IA | `Catalogador.java` (las instrucciones). |
| Subir la versión | `android:versionCode` y `android:versionName` en `AndroidManifest.xml`, y `VERSION` en `AjustesActivity.java`. |

Después de cambiar algo: `bash build_termux.sh` y actualiza la app. Si cambias de llave, Android pide desinstalar
(eso borra los datos): haz un respaldo antes.

---

## 10. Seguridad, en corto

- Tus datos no salen del celular, salvo las fotos y los textos que se le mandan a la IA que elegiste.
- `PreciosProvider` solo lo pueden leer apps firmadas con **tu** llave.
- La pantalla de Luis Agent la puede abrir cualquier app o página con un enlace, por eso **todo lo que cambia algo
  pide confirmación** (cambiar, borrar, respaldar) y en WhatsApp nada se envía solo.
- `ArchivosProvider` solo deja leer 3 carpetas y solo deja escribir en la de la cámara.
- Los respaldos llevan tus claves de IA a propósito (para pasarlas a otro celular): guárdalos en un lugar seguro.
