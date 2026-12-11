# Catálogo MN 1.4: errores corregidos y mejoras

Revisión completa de la 1.3: los 44 archivos Java (16,572 líneas), el manifest, los recursos y el script de Termux.
Se compiló con las mismas herramientas que usas en Termux (aapt2, javac, d8, apksigner) y se probó la lógica en la
computadora. Abajo está **qué fallaba**, **por qué** y **qué se cambió**.

Versión nueva: `versionCode 5`, `versionName 1.4`. Se instala encima de la 1.3 con "Actualizar" si la firmas con la
misma llave: tus productos, fotos y ajustes se quedan.

---

## Errores que sí pasaban (corregidos)

### 1. No compilaba con Java 21 en Termux (d8 tronaba)
- **Qué pasaba:** en el paso 4/6 (d8) salía `NullPointerException: Cannot invoke "String.length()" because "<parameter1>" is null`.
- **Por qué:** el `javac` de Java 21 guarda los parámetros de los constructores de las clases anónimas
  (por ejemplo `AjustesActivity$1`) sin nombre, y el d8 de build-tools 34 no lo soporta.
- **Arreglo:** `javac ... -parameters` en `build_termux.sh` y en el método "a mano" del `LEEME.txt`.
  Con Java 17 no estorba. El script ahora dice que sirve `openjdk-17` u `openjdk-21`.

### 2. Un respaldo dañado podía colgar la app para siempre
- **Qué pasaba:** al restaurar un `.json`/`.zip` con un carácter raro dentro de una lista (por ejemplo un archivo
  cortado o editado a mano), la restauración se quedaba "pensando" sin fin, gastando batería al 100 %.
- **Por qué:** `Json.Lector.saltar()` no avanzaba cuando encontraba algo que no era un valor JSON: ciclo infinito.
- **Arreglo:** ahora da el error claro "JSON: valor inválido" (archivo `Json.java`).
- **Prueba:** con la 1.3 las dos pruebas se colgaban; con la 1.4 terminan con el error claro.

### 3. Podía borrar fotos originales de tu galería
- **Qué pasaba:** después de catalogar una foto que llegó como archivo (`file://`, por ejemplo compartida desde un
  explorador de archivos en Android 9), la app borraba el archivo original.
- **Por qué:** el código borraba todo lo que llegara como `file://`, pensando que siempre era la foto temporal de la
  cámara.
- **Arreglo:** solo se borra si el archivo está en la carpeta temporal de la cámara de la propia app
  (`Base.borrarSiEsDeCamara`, usado en `CapturaActivity` y `ProductoActivity`).

### 4. Una foto dañada tumbaba todo el catálogo en PDF
- **Qué pasaba:** si una sola foto (o el logo) estaba dañada o cortada, "Mandar catálogo" fallaba completo.
- **Arreglo:** la foto mala se salta y en su lugar sale el recuadro "Sin foto"; el resto del PDF se arma normal
  (`CatalogoPdf.foto()` y `MandarHoja.armar`). Se revisa antes de escribir nada, así el PDF nunca queda a medias.
- **Prueba:** catálogo con el logo y 2 fotos dañadas: se arma y se lee bien.

### 5. Importar un catálogo "re-guardado" ponía fotos equivocadas o faltaban
- **Qué pasaba:** si tu PDF de Catálogo MN pasó por otra app (para comprimirlo, unirlo, firmarlo, mandarlo por
  algunos servicios), al importarlo salían fotos de otro producto o sin foto.
- **Por qué:** los datos que van dentro del PDF guardan el número interno de cada foto, y esas apps renumeran todo.
- **Arreglo:** al importar se revisa cada producto: si sus números ya no son las fotos de su hoja, se toman las fotos
  que de verdad están dibujadas en esa hoja, en el mismo orden (`ImportarPdf.revisarFotos`, `PdfLector.fotosDeHoja`).
- **Prueba:** el mismo catálogo re-guardado con otra herramienta: antes se leían 6 de 15 fotos y solo 2 en su lugar;
  ahora 15 de 15, cada una con su producto.

### 6. Claude: la búsqueda en internet estaba en la versión vieja y el JSON podía salir cortado
- **Búsqueda:** Claude Haiku 5.5 (el modelo que usa la app) ya tiene la búsqueda nueva (`web_search_20260318`), que
  filtra los resultados antes de leerlos: más precisa y gasta menos. La app usaba la vieja (`web_search_20250305`).
  Ahora elige sola la que le toca a cada modelo (la nueva en Claude 4.6 en adelante, la básica en los anteriores).
- **Si tu cuenta no deja buscar:** antes, un "permiso denegado" de la búsqueda se tomaba como "clave mala". Ahora
  prueba la búsqueda nueva, luego la básica y, si ninguna está permitida, contesta sin buscar.
- **Respuesta cortada:** Haiku 5.5 piensa antes de contestar y eso cuenta en el tope de 8192; con varias fotos el
  JSON podía salir incompleto. Ahora el tope es 16000 (8192 en los modelos `claude-3-…`, que no aceptan más).
- **Búsquedas largas:** cuando Claude pausa una búsqueda larga, ahora puede seguir hasta 4 veces (antes 2) y
  manda el mismo "contenedor" que exige la búsqueda nueva.
- Si el modelo guardado ya no existe, elige el mejor de tu cuenta y **vuelve a buscar** con la herramienta correcta.

### 7. ChatGPT: si el modelo ya no existía, se apagaba la búsqueda en internet
- **Qué pasaba:** con un modelo retirado y "Investigar en internet" prendido, la app reintentaba el mismo modelo sin
  búsqueda y luego cambiaba de modelo... pero ya sin buscar.
- **Arreglo:** primero cambia a otro modelo de tu cuenta y vuelve a intentar **con** búsqueda; solo si ese modelo no
  deja buscar, contesta sin ella. Al elegir otro modelo se saltan los `codex`, `-pro` y `oss` (no sirven para esto).

### 8. Luis Agent (o cualquier app o página) podía sacar un respaldo con tus claves sin preguntarte
- **Qué pasaba:** el comando `respaldo` de la pantalla para Luis Agent guardaba en Descargas un `.zip` con tus claves
  de IA sin pedir confirmación (todos los demás comandos que cambian algo sí preguntan). Esa pantalla la puede abrir
  cualquier app o página con un enlace.
- **Arreglo:** ahora pregunta "¿Hacer un respaldo?" y explica que lleva tus claves.

### 9. Importar de un PDF: quitar/deshacer podía chocar con el guardado
- **Qué pasaba:** "Quitar" y "Deshacer" cambiaban la lista de artículos sin el candado que usa el hilo que la guarda;
  si coincidían, podía salir un error (`ConcurrentModificationException`) y cerrarse la app.
- **Arreglo:** `Importacion.quitar()` y `Importacion.regresar()` con el mismo candado.

### 10. Ajustes no se ponían al día después de restaurar
- **Qué pasaba:** después de restaurar un respaldo, el interruptor "Investigar en internet" seguía mostrando el valor
  anterior hasta salir y volver a entrar.
- **Arreglo:** los tres interruptores se pintan con lo guardado cada vez que la pantalla se actualiza.

### 11. Mayúsculas según el idioma del teléfono
- **Qué pasaba:** `toUpperCase()` sin idioma fijo: con el teléfono en turco (u otros), la "i" se volvía "İ" y en el
  PDF salía un signo raro. Afectaba categorías, títulos del PDF, tarjetas y el nombre del negocio en Inicio.
- **Arreglo:** `toUpperCase(Locale.ROOT)` en `CatalogoPdf`, `Tarjetas`, `MainActivity` y `PreciosProvider`.

### 12. Detalles menores
- `Base.avisoConAcciones`: un botón sin acción tronaba al tocarlo; ahora solo cierra el aviso.
- `RespaldoDatos`: los respaldos decían `"Catalogo MN 1.0"`; ahora dicen la versión real.
- `AndroidManifest.xml`: el enlace `catalogomn.invalid` queda marcado como "no es App Link" (`autoVerify="false"`),
  que es lo correcto porque ese dominio no existe a propósito.
- `Compartir.Descargas29`: marcado con `@TargetApi(29)` (solo se usa en Android 10+); `lint` ya no da error.

---

## Mejoras

- **"Volver a los ajustes recomendados"** (Ajustes → Tus datos): regresa el estilo, el respaldo semanal, la búsqueda
  en internet, "Leer precios directo" y "mandar solo disponibles" a como vienen de fábrica. No toca tu negocio,
  WhatsApp, logo, mensaje, moneda, claves de IA, reglas de precio ni productos. Pregunta antes.
- **"Llenar los niveles vacíos con precios sugeridos"** (Precios automáticos): pone un precio de arranque en los
  niveles vacíos (la mitad de cada rango: 250 · 1,000 · 2,300 · 4,500 · 7,500 con los rangos de fábrica). Te enseña
  los montos y pregunta antes; los niveles que ya tienen precio no se tocan.
  *No se llenan solos a propósito:* el precio es decisión tuya y un precio automático equivocado le llegaría a tus
  clientes en el PDF.
- **La IA recibe una lista con tope:** al catalogar, la lista de productos para comparar llevaba **todos** los
  pendientes; con cientos, cada pregunta salía más lenta y más cara. Ahora van los 150 pendientes más nuevos
  (y hasta 250 en total, como antes).
- **3 hilos de trabajo en segundo plano** (antes 2): un PDF grande y un respaldo al mismo tiempo ya no dejan
  esperando lo rápido (guardar, cargar el logo…).

---

## Cómo se probó

| Prueba | Resultado |
|---|---|
| Compilar con el script de Termux (aapt2 → javac `--release 11` → d8 → zipalign → apksigner) | APK de 749 KB, 129 clases, firma v1 + v2 + v3 verificada |
| Compilar **sin** zipalign (por si tu Termux no lo trae) | Funciona: `resources.arsc` queda sin comprimir y alineado (Android 11+ lo instala) |
| `lint` de Android | 1.3: 1 error (NewApi) y 64 avisos. 1.4: 0 errores y 53 avisos (los de la lista de abajo) |
| Revisión de APIs contra Android 9 (minSdk 28) | Solo `MediaStore.Downloads` (Android 10+), y se usa solo en Android 10+ |
| Pruebas de la lógica en la computadora (JSON, PDF, comandos de Luis Agent, reglas de precio, respaldos) | Todo bien |
| Claude y ChatGPT contra un servidor falso (pausa de búsqueda, cuenta sin búsqueda, modelo retirado) | Todo bien |
| PDF con logo y fotos dañadas | Se arma; donde faltó la foto dice "Sin foto" |
| Catálogo re-guardado por otra herramienta | 15 de 15 fotos en su lugar (antes 6 legibles, 2 en su lugar) |
| 1,600 PDFs dañados a propósito (cortados, con bytes cambiados, números raros) | 0 cuelgues, 0 errores raros |

Lo que **no** se pudo probar aquí: tocar la app en un teléfono real (pantallas, cámara, WhatsApp) y llamadas reales
a Claude, ChatGPT o Gemini (no hay claves en esta revisión). La parte de red se probó con un servidor falso que
contesta igual que las APIs.

---

## Avisos de `lint` que se dejaron así (a propósito)

- **SetTextI18n:** textos escritos directo en el código en vez de `strings.xml`. Solo importa si traduces la app.
- **MonochromeLauncherIcon:** el ícono temático de Android 13. El dibujo actual es un cuadro negro completo; usarlo
  como ícono temático saldría como una mancha. Hace falta un dibujo de una sola silueta para agregarlo.
- **ExifInterface:** lint sugiere la versión de AndroidX; con minSdk 28 la de Android funciona bien.
- **ViewConstructor:** `Icono` y `Proporcion` no se usan desde XML, no necesitan esos constructores.
- **ObsoleteSdkInt / IconDuplicates:** la carpeta `mipmap-anydpi-v26` y los dos íconos iguales funcionan bien así.
