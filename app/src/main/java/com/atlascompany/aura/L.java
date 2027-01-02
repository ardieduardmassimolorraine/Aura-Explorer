package com.atlascompany.aura;

import android.content.Context;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** English is the source text; Spanish is looked up from it. */
final class L {
    static boolean es;
    private static final Map<String, String> ES = new HashMap<>();

    static void load(Context c) {
        int lang = c.getSharedPreferences("aura", Context.MODE_PRIVATE).getInt("lang", 0);
        es = lang == 2 || (lang == 0 && "es".equals(Locale.getDefault().getLanguage()));
    }

    static String t(String s) {
        if (!es) return s;
        String v = ES.get(s);
        return v == null ? s : v;
    }

    static String f(String s, Object... args) {
        return String.format(Locale.getDefault(), t(s), args);
    }

    private static void add(String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2) ES.put(pairs[i], pairs[i + 1]);
    }

    static {
        add("Cannot open this file", "No se puede abrir este archivo");
        add("Internal", "Interno", "Internal storage", "Almacenamiento interno", "SD card", "Tarjeta SD",
            "Home", "Inicio", "Up", "Subir", "Places", "Lugares", "New", "Nuevo", "Analyze", "Analizar",
            "Up one folder", "Subir una carpeta", "Theme", "Tema", "View", "Vista",
            "Small grid", "Cuadrícula pequeña", "Medium grid", "Cuadrícula mediana", "Large grid", "Cuadrícula grande",
            "Black", "Negro", "Daylight", "Día", "Gold", "Oro", "Emerald", "Esmeralda", "Sunset", "Atardecer", "Ruby", "Rubí",
            "Folders", "Carpetas", "Latest files", "Últimos archivos", "Categories", "Categorías", "Other", "Otros", "Panels", "Paneles", "%d panels", "%d paneles", "Panel %d", "Panel %d",
            "Copy to…", "Copiar a…", "Move to…", "Mover a…", "Extract into panel %d", "Extraer en el panel %d",
            "Search", "Buscar", "Menu", "Menú", "Close", "Cerrar", "Back", "Atrás", "Save", "Guardar", "Cancel", "Cancelar",
            "OK", "Aceptar", "Done", "Listo", "Share", "Compartir", "Delete", "Eliminar", "Rename", "Renombrar", "Details", "Detalles",
            "Cut", "Cortar", "Copy", "Copiar", "Move", "Mover", "Paste", "Pegar", "Extract", "Extraer", "Compress", "Comprimir", "More", "Más",
            "Open", "Abrir", "Open with…", "Abrir con…", "Edit as text", "Editar como texto", "Select all", "Seleccionar todo",
            "Pin to top", "Fijar arriba", "Unpin", "Desfijar", "Add to Places", "Agregar a Lugares", "Remove from Places", "Quitar de Lugares",
            "Open in other panel", "Abrir en el otro panel", "New folder with these", "Nueva carpeta con estos",
            "Sort by", "Ordenar por", "Name", "Nombre", "Newest", "Más recientes", "Largest", "Más grandes", "Type", "Tipo",
            "Refresh", "Actualizar", "Settings", "Ajustes", "Grid view", "Vista en cuadrícula", "List view", "Vista en lista",
            "Folder", "Carpeta", "Text file", "Archivo de texto", "Markdown note", "Nota Markdown", "Folder name", "Nombre de la carpeta", "File name", "Nombre del archivo",
            "%d item", "%d elemento", "%d items", "%d elementos", "%d selected", "%d seleccionados", "Tip: hold Cut or Copy to paste in another folder", "Consejo: mantén Cortar o Copiar para pegar en otra carpeta", "Today", "Hoy", "Yesterday", "Ayer",
            "Empty folder", "Carpeta vacía", "Android does not allow access to this folder", "Android no permite entrar a esta carpeta",
            "Searching…", "Buscando…", "Nothing found", "Sin resultados", "Search this folder and subfolders", "Buscar en esta carpeta y subcarpetas",
            "All", "Todo", "Images", "Imágenes", "Videos", "Videos", "Audio", "Audio", "Documents", "Documentos", "Archives", "Comprimidos", "Apps (APK)", "Apps (APK)",
            "Downloads", "Descargas", "Recent", "Recientes", "%s free", "%s libres", "%s free of %s", "%s libres de %s", "%s used", "%s usados",
            "Trash", "Papelera", "To Trash", "A la papelera", "Delete forever", "Borrar para siempre", "Delete %d item(s)?", "¿Eliminar %d elemento(s)?",
            "Trash keeps them recoverable. Deleting forever cannot be undone.", "La papelera permite recuperarlos. Borrar para siempre no se puede deshacer.",
            "Copy to %d", "Copiar a %d", "Move to %d", "Mover a %d", "Copy %d item(s)", "Copiar %d elemento(s)", "Move %d item(s)", "Mover %d elemento(s)",
            "To: %s", "A: %s", "Don't ask again", "No volver a preguntar", "Paste %d here", "Pegar %d aquí",
            "Some names already exist", "Algunos nombres ya existen", "Keep both", "Conservar ambos", "Replace existing", "Reemplazar", "Skip existing", "Omitir",
            "Copying", "Copiando", "Moving", "Moviendo", "Deleting", "Eliminando", "Moving to Trash", "Enviando a la papelera",
            "Compressing", "Comprimiendo", "Extracting", "Extrayendo", "Calculating", "Calculando", "Checking", "Revisando", "Cancelling…", "Cancelando…",
            "Not completed", "No se completó", "Cancelled", "Cancelado",
            "ZIP name", "Nombre del ZIP", "Password (leave empty for none)", "Contraseña (vacío = sin contraseña)", "Password", "Contraseña",
            "Extract here, into \"%s\"", "Extraer aquí, en \"%s\"", "Extract into the other panel", "Extraer en el otro panel",
            "This archive needs a password", "Este archivo necesita contraseña",
            "Invalid name", "Nombre no válido", "That name already exists", "Ese nombre ya existe", "Could not rename", "No se pudo renombrar",
            "Could not create it", "No se pudo crear", "No app can open this file", "Ninguna app puede abrir este archivo",
            "Folders cannot be shared. Compress them first.", "Las carpetas no se comparten. Comprímelas primero.",
            "Size", "Tamaño", "Files", "Archivos", "Folders", "Carpetas", "Modified", "Modificado",
            "Allow access to your files", "Permite el acceso a tus archivos", "Allow", "Permitir", "Not now", "Ahora no",
            "Aura Explorer reads your phone's files directly. Nothing is uploaded anywhere. Turn on \"Allow access to manage all files\" on the next screen.",
            "Aura Explorer lee los archivos de tu teléfono directamente. Nada se sube a ningún lado. Activa \"Permitir acceso para administrar todos los archivos\" en la siguiente pantalla.",
            "Pinned", "Fijados", "Add current folder", "Agregar la carpeta actual", "Hold a place to edit it", "Mantén presionado un lugar para editarlo",
            "Move up", "Subir en la lista", "Move down", "Bajar en la lista", "Remove", "Quitar", "Restore default places", "Restaurar lugares originales",
            "Storage", "Almacenamiento", "STORAGE", "ALMACENAMIENTO", "SETTINGS", "AJUSTES", "PC LINK", "CONECTAR PC",
            "Largest files", "Archivos más grandes", "By folder", "Por carpetas", "Scanning… %s files, %s", "Analizando… %s archivos, %s",
            "Open in panel", "Abrir en el panel", "Show in folder", "Mostrar en su carpeta", "Tap to enter. Hold for options.", "Toca para entrar. Mantén presionado para opciones.",
            "Delete forever?", "¿Borrar para siempre?", "This cannot be undone.", "No se puede deshacer.",
            "Appearance", "Apariencia", "Theme", "Tema", "Accent color", "Color principal", "Language", "Idioma", "Automatic", "Automático",
            "Dark", "Oscuro", "Pure black", "Negro puro", "Midnight", "Medianoche", "Prisma", "Prisma", "Add panel", "Añadir panel", "Graphite", "Grafito", "Light", "Claro",
            "Neon red", "Rojo neón", "Violet", "Violeta", "Cyan", "Cian", "Emerald", "Esmeralda", "Gold", "Dorado", "Blue", "Azul", "Pink", "Rosa", "Orange", "Naranja",
            "Animations", "Animaciones", "Compact list", "Lista compacta", "Panels", "Paneles", "Start panels in", "Los paneles inician en",
            "Last folder used", "La última carpeta usada", "Ask before copy or move", "Preguntar antes de copiar o mover",
            "When you drop files", "Al soltar archivos arrastrados", "Ask", "Preguntar", "Show hidden files", "Mostrar archivos ocultos",
            "Show folder sizes", "Mostrar el peso de las carpetas", "Thumbnails", "Miniaturas", "Use built-in viewers and players", "Usar los visores y reproductores propios",
            "Manage Places", "Administrar Lugares", "About", "Acerca de", "Empty Trash", "Vaciar la papelera", "Trash is empty", "La papelera está vacía",
            "Unsaved changes", "Cambios sin guardar", "Discard", "Descartar", "Saved", "Guardado", "Could not save", "No se pudo guardar",
            "This is not a UTF-8 text file", "No es un archivo de texto UTF-8", "Cannot open this file here (limit 512 KB)", "No se puede abrir aquí (límite 512 KB)",
            "Cannot play this file", "No se puede reproducir este archivo", "Cannot show this file", "No se puede mostrar este archivo",
            "Queue", "Lista de reproducción", "Shuffle", "Aleatorio", "Repeat", "Repetir", "Previous", "Anterior", "Next", "Siguiente", "Play", "Reproducir",
            "No computer program needed", "No necesitas instalar nada en la PC",
            "1. Connect the phone and the computer to the same Wi-Fi", "1. Conecta el teléfono y la computadora al mismo Wi-Fi",
            "2. On the computer, open Chrome, Edge or Safari and type this address:", "2. En la computadora abre Chrome, Edge o Safari y escribe esta dirección:",
            "3. Type this PIN", "3. Escribe este PIN", "Copy address", "Copiar dirección", "Address copied", "Dirección copiada",
            "Allow the computer to change files", "Permitir que la PC modifique archivos",
            "Keep this screen open. The connection is not encrypted, so use only a Wi-Fi you trust.", "Deja esta pantalla abierta. La conexión no está cifrada: usa solo un Wi-Fi de confianza.",
            "Select", "Seleccionar", "Invert selection", "Invertir selección", "Name, date or size", "Nombre, fecha o peso",
            "Type a name, a date (2024, today) or a size (>10mb)", "Escribe un nombre, una fecha (2024, hoy) o un peso (>10mb)",
            "Any date", "Cualquier fecha", "Last 7 days", "Últimos 7 días", "Last 30 days", "Últimos 30 días", "Last year", "Último año",
            "Only for this folder", "Solo en esta carpeta", "Add this folder", "Agregar esta carpeta", "Add another folder…", "Agregar otra carpeta…",
            "Add", "Agregar", "Up one level", "Subir un nivel", "Move earlier", "Mover antes", "Move later", "Mover después",
            "Duplicates", "Duplicados", "Comparing files…", "Comparando archivos…", "No duplicate files", "No hay archivos duplicados",
            "%s can be freed", "Se pueden liberar %s", "Copies are listed together. Keep one of each.", "Las copias salen juntas. Conserva una de cada una.",
            "Volume %d%%", "Volumen %d%%", "Brightness %d%%", "Brillo %d%%", "Graphite", "Grafito", "Ocean", "Océano", "Mint", "Menta",
            "Connect to PC", "Conectar a la PC", "CONNECT TO PC", "CONECTAR A LA PC", "Connected to %s", "Conectado a %s", "Connecting to %s…", "Conectando con %s…",
            "Manage the files from the computer. You can go back and keep using the phone.", "Administra los archivos desde la computadora. Puedes volver y seguir usando el teléfono.",
            "Let the computer change files", "Permitir que la PC modifique archivos", "Disconnect", "Desconectar",
            "See your phone and your computer side by side.", "Tu teléfono y tu computadora, lado a lado.",
            "1.  On the computer, open Aura Explorer for Windows.\n2.  Use the same Wi-Fi on both.\n3.  Scan the code on the computer screen.",
            "1.  En la computadora abre Aura Explorer para Windows.\n2.  Usa el mismo Wi-Fi en los dos.\n3.  Escanea el código de la pantalla de la computadora.",
            "Scan QR code", "Escanear código QR", "Paste code", "Pegar código", "Get the Windows program on your computer at %s", "Descarga el programa para Windows desde tu computadora en %s",
            "Point at the code on the computer", "Apunta al código de la computadora", "That is not an Aura code", "Ese no es un código de Aura",
            "The computer disconnected", "La computadora se desconectó",
            "Could not connect. Check that both are on the same Wi-Fi and that Windows allowed it.", "No se pudo conectar. Revisa que ambos estén en el mismo Wi-Fi y que Windows lo haya permitido.",
            "Connect the phone to Wi-Fi first", "Conecta primero el teléfono al Wi-Fi", "Could not start the connection", "No se pudo iniciar la conexión");
        add("No folder", "Sin carpeta");
        add("No data", "Sin datos");
        add("Show playing", "Ver la que suena");
        add("Copy here", "Copiar aquí");
        add("Move here", "Mover aquí");
        add("Select files", "Seleccionar archivos");
        add("Tasks", "Tareas");
        add("Computer files", "Archivos de la PC");
        add("Open this folder in panel %d too", "Abrir esta carpeta también en el panel %d");
        add("Go to internal storage", "Ir al almacenamiento interno");
        add("Close this panel", "Cerrar este panel");
        add("Compress to ZIP", "Comprimir en ZIP");
        add("Send to the computer", "Enviar a la PC");
        add("Moving %s", "Moviendo %s");
        add("Copying %s", "Copiando %s");
        add("Deleting %s", "Borrando %s");
        add("Moving %s to Trash", "Moviendo %s a la Papelera");
        add("Compressing %s", "Comprimiendo %s");
        add("Reading…", "Leyendo…");
        add("Extract all", "Extraer todo");
        add("Extract selected (%d)", "Extraer selección (%d)");
        add("Extract into panel %d", "Extraer en el panel %d");
        add("Opening %s", "Abriendo %s");
        add("Nothing to extract", "No hay nada que extraer");
        add("protected", "protegido");
        add("Could not open this archive. It may be damaged or incomplete.", "No se pudo abrir este archivo comprimido. Puede estar dañado o incompleto.");
        add("This archive needs a password", "Este archivo comprimido tiene contraseña");
        add("Enter password", "Escribir contraseña");
        add("Wrong password", "Contraseña incorrecta");
        add("This is a copy. Changes are not saved into the archive.", "Es una copia. Los cambios no se guardan dentro del comprimido.");
        add("Could not extract. The archive may need a password, be damaged or incomplete.", "No se pudo extraer. Puede necesitar contraseña, estar dañado o incompleto.");
        add("Could not extract. Wrong password, or the archive is damaged or incomplete.", "No se pudo extraer. Contraseña incorrecta, o el archivo está dañado o incompleto.");
        add("Show in folder", "Ver en su carpeta");
        add("%d result", "%d resultado");
        add("General", "General");
        add("File", "Archivo");
        add("Location", "Ubicación");
        add("Calculating…", "Calculando…");
        add("Contains", "Contiene");
        add("Created", "Creado");
        add("Image", "Imagen");
        add("Resolution", "Resolución");
        add("Megapixels", "Megapíxeles");
        add("Format", "Formato");
        add("Taken", "Tomada");
        add("Camera", "Cámara");
        add("Aperture", "Apertura");
        add("Exposure", "Exposición");
        add("ISO", "ISO");
        add("Focal length", "Distancia focal");
        add("GPS", "GPS");
        add("Video", "Video");
        add("Duration", "Duración");
        add("Artist", "Artista");
        add("Album", "Álbum");
        add("Genre", "Género");
        add("Year", "Año");
        add("Bitrate", "Tasa de bits");
        add("Video codec", "Códec de video");
        add("Frame rate", "Cuadros por segundo");
        add("Audio codec", "Códec de audio");
        add("Sample rate", "Frecuencia de muestreo");
        add("Document", "Documento");
        add("Pages", "Páginas");
        add("App", "Aplicación");
        add("Package", "Paquete");
        add("Version", "Versión");
        add("Needs Android", "Requiere Android");
        add("Permissions", "Permisos");
        add("Archive", "Archivo comprimido");
        add("Unpacked size", "Tamaño descomprimido");
        add("Protected", "Protegido");
        add("Yes", "Sí");
        add("No", "No");
        add("Text", "Texto");
        add("Lines", "Líneas");
        add("Words", "Palabras");
        add("Characters", "Caracteres");
        add("Checksum", "Suma de verificación");
        add("Copy path", "Copiar ruta");
        add("Copied", "Copiado");
        add("Aura closed unexpectedly", "Aura se cerró inesperadamente");
        add("Copy report", "Copiar informe");
        add("Write here…", "Escribe aquí…");
        add("Read", "Leer");
        add("Write", "Escribir");
        add("Redo", "Rehacer");
        add("Heading", "Título");
        add("Bold", "Negrita");
        add("Italic", "Cursiva");
        add("Strikethrough", "Tachado");
        add("Checkbox", "Casilla");
        add("Bullet list", "Lista con viñetas");
        add("Numbered list", "Lista numerada");
        add("Quote", "Cita");
        add("Code", "Código");
        add("Link to a note", "Enlace a una nota");
        add("Web link", "Enlace web");
        add("Larger text", "Texto más grande");
        add("Smaller text", "Texto más pequeño");
        add("The file was changed elsewhere. Your text is now in %s", "El archivo cambió en otro lado. Tu texto quedó en %s");
        add("%d files · %d folders", "%d archivos · %d carpetas");
        add("%d channels", "%d canales");
        add("Copy the report and paste it in the chat so it can be fixed. It holds no files of yours.", "Copia el informe y pégalo en el chat para arreglarlo. No contiene archivos tuyos.");
        add("Words: %d", "Palabras: %d");
        add("This panel shows…", "Este panel muestra…");
        add("Connect a PC or phone", "Conectar PC o teléfono");
        add("Show %s here", "Mostrar %s aquí");
        add("Show this phone here", "Mostrar este teléfono aquí");
        add("Send to %s", "Enviar a %s");
        add("Open the folder you want and press Paste", "Abre la carpeta que quieras y pulsa Pegar");
        add("Rename one at a time on another device", "En otro dispositivo, renombra uno por uno");
        add("HISTORY", "HISTORIAL");
        add("History", "Historial");
        add("Clear history?", "¿Borrar el historial?");
        add("Only this list is erased. Your files are not touched.", "Solo se borra esta lista. Tus archivos no se tocan.");
        add("Clear", "Borrar");
        add("Copies, moves, deletes and archives will be listed here.", "Aquí aparecerán las copias, movimientos, borrados y archivos comprimidos.");
        add("Renamed %s", "Se renombró %s");
        add("Workspaces", "Espacios de trabajo");
        add("Save these panels", "Guardar estos paneles");
        add("Workspace name", "Nombre del espacio");
        add("Saved. Hold it to remove it.", "Guardado. Mantenlo pulsado para quitarlo.");
        add("Remove this workspace? Its folders stay.", "¿Quitar este espacio? Sus carpetas se quedan.");
        add("Tools", "Herramientas");
        add("Details", "Detalles");
        add("Grid", "Cuadrícula");
        add("View", "Vista");
        add("Map", "Mapa");
        add("Paused", "En pausa");
        add("Pause", "Pausar");
        add("Resume", "Reanudar");
        add("Inside files", "Dentro de archivos");
        add("Simple list", "Lista simple");
        add("Details view", "Vista de detalles");
        add("Quick preview", "Vista rápida");
        add("Edit images", "Editar imágenes");
        add("Organize into folders", "Organizar en carpetas");
        add("Compress to 7z", "Comprimir en 7z");
        add("7z name", "Nombre del 7z");
        add("New copies are made; the originals stay as they are.", "Se crean copias nuevas; los originales quedan igual.");
        add("Rotate right", "Girar a la derecha");
        add("Rotate left", "Girar a la izquierda");
        add("Resize", "Cambiar tamaño");
        add("Longest side", "Lado más largo");
        add("Convert to JPG", "Convertir a JPG");
        add("Convert to PNG", "Convertir a PNG");
        add("Convert to WebP", "Convertir a WebP");
        add("By type", "Por tipo");
        add("By month", "Por mes");
        add("By year", "Por año");
        add("Other", "Otros");
        add("Could not move it back", "No se pudo devolver");
        add("Welcome to Aura Explorer", "Bienvenido a Aura Explorer");
        add("Swipe to change panel.", "Desliza para cambiar de panel.");
        add("Pinch to change between list and grid.", "Pellizca para cambiar entre lista y cuadrícula.");
        add("Hold a file and slide to select several.", "Mantén pulsado un archivo y desliza para seleccionar varios.");
        add("Vault, clipboard, Drop Zone and automations are in the menu, under Tools.", "El Baúl, el portapapeles, la Drop Zone y las automatizaciones están en el menú, en Herramientas.");
        add("Start", "Empezar");
        add("The picture is too big for this phone", "La imagen es demasiado grande para este teléfono");
        add("Onyx", "Ónix");
        add("Ivory", "Marfil");
        add("Carbon Red", "Carbono rojo");
        add("MUSIC TAGS", "ETIQUETAS DE MÚSICA");
        add("Edit music tags", "Editar etiquetas de música");
        add("%d songs. Empty fields stay as they are.", "%d canciones. Los campos vacíos no cambian.");
        add("Cover", "Portada");
        add("Choose cover", "Elegir portada");
        add("Save tags", "Guardar etiquetas");
        add("Tags: %d songs", "Etiquetas: %d canciones");
        add("Saving the tags", "Guardando las etiquetas");
        add("Not changed: %d", "Sin cambiar: %d");
        add("Could not open the picture", "No se pudo abrir la imagen");
        add("This file's tags are in a form Aura cannot change safely", "Las etiquetas de este archivo no se pueden cambiar sin riesgo");
        add("That cover picture is too large", "Esa portada es demasiado grande");
        add("The sound would have changed, so nothing was touched", "El sonido habría cambiado, así que no se tocó nada");
        add("The file changed meanwhile", "El archivo cambió mientras tanto");
        add("Choose a color", "Elegir un color");
        add("Remove icon and color", "Quitar icono y color");
        add("Red", "Rojo");
        add("Orange", "Naranja");
        add("Gold", "Dorado");
        add("Green", "Verde");
        add("Teal", "Turquesa");
        add("Blue", "Azul");
        add("Silver", "Plata");
        add("Graphite", "Grafito");
        add("Color set on %s", "Color puesto en %s");
        add("Save as template", "Guardar como plantilla");
        add("Template name", "Nombre de la plantilla");
        add("Template saved", "Plantilla guardada");
        add("From a template", "Desde plantilla");
        add("Delete template", "Borrar plantilla");
        add("Music project", "Proyecto de música");
        add("Video project", "Proyecto de video");
        add("Study", "Estudio");
        add("Work", "Trabajo");
        add("Samples", "Muestras");
        add("Projects", "Proyectos");
        add("Exports", "Exportados");
        add("Cover art", "Portadas");
        add("Footage", "Material");
        add("Edits", "Ediciones");
        add("Notes", "Notas");
        add("Readings", "Lecturas");
        add("Exams", "Exámenes");
        add("Design", "Diseño");
        add("Delivery", "Entrega");
        add("Backup", "Copia de seguridad");
        add("Back up my settings", "Guardar copia de mis ajustes");
        add("Restore settings from a backup", "Restaurar ajustes desde una copia");
        add("Backup saved", "Copia guardada");
        add("Send a copy to Drive or to another phone to keep it safe.", "Envía una copia a Drive o a otro teléfono para tenerla segura.");
        add("Could not make the backup", "No se pudo hacer la copia");
        add("Settings restored", "Ajustes restaurados");
        add("This is not an Aura backup", "Esto no es una copia de Aura");
        add("Back up as ZIP", "Copia de seguridad en ZIP");
        add("Keep the backups outside the folder", "Guarda las copias fuera de la carpeta");
        add("The backup did not read back well", "La copia no se leyó bien al verificarla");
        add("every %d days", "cada %d días");
        add("How often", "Cada cuánto");
        add("Folder icon", "Icono de carpeta");
        add("It is saved inside the folder, so it goes wherever the folder goes.", "Se guarda dentro de la carpeta, así va a donde vaya la carpeta.");
        add("Choose a picture", "Elegir una imagen");
        add("Remove icon", "Quitar icono");
        add("Use as icon of this folder", "Usar como icono de esta carpeta");
        add("Could not set the icon", "No se pudo poner el icono");
        add("Icon set on %s", "Icono puesto en %s");
        add("Icon removed from %s", "Icono quitado de %s");
        add("Created %s", "Creado: %s");
        add("VAULT", "BÓVEDA");
        add("Vault", "Bóveda");
        add("Lock", "Bloquear");
        add("Create Vault", "Crear bóveda");
        add("Files put in the Vault are encrypted on this phone. Choose a password of 6 or more characters.", "Lo que guardes en la bóveda se cifra en este teléfono. Elige una contraseña de 6 o más caracteres.");
        add("If you forget it, nobody can open the files. There is no recovery.", "Si la olvidas, nadie podrá abrir los archivos. No hay recuperación.");
        add("Password", "Contraseña");
        add("Repeat password", "Repite la contraseña");
        add("Use 6 or more characters", "Usa 6 o más caracteres");
        add("The two passwords differ", "Las contraseñas no coinciden");
        add("The Vault is locked.", "La bóveda está bloqueada.");
        add("The Vault is locked", "La bóveda está bloqueada");
        add("Unlocking", "Desbloqueando");
        add("Use fingerprint", "Usar huella");
        add("Use password", "Usar contraseña");
        add("Unlock with fingerprint", "Desbloquear con huella");
        add("Turn fingerprint off", "Desactivar huella");
        add("Fingerprint is on", "Huella activada");
        add("Fingerprint did not work. Use the password.", "La huella no funcionó. Usa la contraseña.");
        add("The Vault could not be read.", "No se pudo leer la bóveda.");
        add("Empty. In the explorer, select files, then More → Move to Vault.", "Vacía. En el explorador selecciona archivos y luego Más → Mover a la bóveda.");
        add("Tap to open · hold to restore or delete", "Toca para abrir · mantén para restaurar o borrar");
        add("Open", "Abrir");
        add("Restore to its folder", "Restaurar a su carpeta");
        add("Restoring", "Restaurando");
        add("Delete forever", "Borrar para siempre");
        add("It is removed from the Vault and cannot be recovered.", "Se quita de la bóveda y no se puede recuperar.");
        add("Opening", "Abriendo");
        add("Restore this file to open it with another app", "Restaura el archivo para abrirlo con otra app");
        add("Moving to the Vault", "Moviendo a la bóveda");
        add("Moved into the Vault: %d", "Movidos a la bóveda: %d");
        add("Unlock the Vault to change its options.", "Desbloquea la bóveda para cambiar sus opciones.");
        add("Change password", "Cambiar contraseña");
        add("Current password", "Contraseña actual");
        add("New password", "Contraseña nueva");
        add("Password changed", "Contraseña cambiada");
        add("Save your changes into the Vault?", "¿Guardar los cambios en la bóveda?");
        add("Discard", "Descartar");
        add("Move to Vault", "Mover a la bóveda");
        add("Add to Drop Zone", "Añadir a la zona de paso");
        add("Added to the Drop Zone", "Añadido a la zona de paso");
        add("Drop Zone", "Zona de paso");
        add("Select files anywhere, then More → Add to Drop Zone. Files shared to Aura from other apps land here too.", "Selecciona archivos donde sea y luego Más → Añadir a la zona de paso. Lo que otras apps compartan a Aura también llega aquí.");
        add("Empty the Drop Zone", "Vaciar la zona de paso");
        add("Take out", "Sacar");
        add("Saving to the Drop Zone", "Guardando en la zona de paso");
        add("Not everything could be saved. Allow file access in Aura first.", "No se pudo guardar todo. Primero permite el acceso a archivos en Aura.");
        add("%d saved to the Drop Zone", "%d guardados en la zona de paso");
        add("Shared clipboard", "Portapapeles compartido");
        add("Clipboard", "Portapapeles");
        add("CLIPBOARD", "PORTAPAPELES");
        add("Text to send", "Texto para enviar");
        add("Edit before sending", "Editar antes de enviar");
        add("Keep in the clipboard list", "Guardar en la lista");
        add("Text from %s is ready to paste", "El texto de %s está listo para pegar");
        add("Sent to %s", "Enviado a %s");
        add("Could not send to %s", "No se pudo enviar a %s");
        add("This phone", "Este teléfono");
        add("AUTOMATIONS", "AUTOMATIZACIONES");
        add("Automations", "Automatizaciones");
        add("Automation %s", "Automatización %s");
        add("Move to a folder", "Mover a una carpeta");
        add("Copy to a folder", "Copiar a una carpeta");
        add("Move to Trash", "Mover a la papelera");
        add("Sort into folders by type", "Ordenar en carpetas por tipo");
        add("Runs by itself", "Se ejecuta sola");
        add("Runs when you ask", "Se ejecuta cuando la pides");
        add("A rule moves, copies, sorts or trashes files for you. Nothing is ever erased for good.", "Una regla mueve, copia, ordena o manda a la papelera por ti. Nunca borra para siempre.");
        add("New rule", "Nueva regla");
        add("Sort Downloads by type", "Ordenar Descargas por tipo");
        add("Old screenshots to Trash", "Capturas antiguas a la papelera");
        add("Run now", "Ejecutar ahora");
        add("Edit", "Editar");
        add("Delete rule", "Borrar regla");
        add("Matching files: %d", "Archivos que coinciden: %d");
        add("Nothing to do right now.", "Nada que hacer ahora.");
        add("Done: %d", "Listo: %d");
        add("1 day", "1 día");
        add("Name", "Nombre");
        add("Folder to watch", "Carpeta a vigilar");
        add("Choose folder", "Elegir carpeta");
        add("Choose destination", "Elegir destino");
        add("Which files", "Qué archivos");
        add("Name contains (optional)", "El nombre contiene (opcional)");
        add("Older than", "Más antiguos que");
        add("Any age", "Cualquier fecha");
        add("%d days", "%d días");
        add("What to do", "Qué hacer");
        add("When", "Cuándo");
        add("When you ask", "Cuando la pida");
        add("By itself", "Sola");
        add("It runs when Aura opens and about every 15 minutes; Android decides the exact moment.", "Se ejecuta al abrir Aura y cada 15 minutos aprox.; Android decide el momento exacto.");
        add("Save rule", "Guardar regla");
        add("Trash files by itself?", "¿Mandar a la papelera sola?");
        add("Matching files now: %d. They can be taken back from the Trash.", "Coinciden ahora: %d. Se pueden recuperar de la papelera.");
        add("Files: %d", "Archivos: %d");
        add("Choose this folder", "Elegir esta carpeta");
        add("Choose the folder to watch", "Elige la carpeta a vigilar");
        add("That folder cannot be automated", "Esa carpeta no se puede automatizar");
        add("Choose where the files go", "Elige adónde van los archivos");
        add("The two folders are the same", "Las dos carpetas son la misma");
        add("For the whole storage, choose a type or a name", "Para todo el almacenamiento, elige un tipo o un nombre");
        add("Apps", "Aplicaciones");
        add("Connection", "Conexión");
        add("No connection. It continues when the network is back.", "Sin conexión. Continúa cuando vuelva la red.");
        add("Waiting for %s to come back…", "Esperando a que %s vuelva…");
        add("Sharing this phone: waiting for the other one", "Compartiendo este teléfono: esperando al otro");
        add("Aura must be open there, with both on the same Wi-Fi or both on Tailscale. It reconnects by itself.", "Aura debe estar abierto allí, con ambos en el mismo Wi-Fi o ambos en Tailscale. Se reconecta solo.");
        add("Forget this device", "Olvidar este equipo");
        add("Connect to %s again", "Volver a conectar con %s");
        add("While this is on, a paired phone comes back by itself.", "Mientras esté activo, el teléfono emparejado vuelve solo.");
        add("New code (unpairs)", "Código nuevo (desempareja)");
        add("Compare folders", "Comparar carpetas");
        add("Compare with", "Comparar con");
        add("COMPARE", "COMPARAR");
        add("Comparing…", "Comparando…");
        add("Only in %s (%s)", "Solo en %s (%s)");
        add("Different (%s)", "Distintos (%s)");
        add("Same (%s)", "Iguales (%s)");
        add("Copy %s item(s) to %s", "Copiar %s elemento(s) a %s");
        add("Nothing here", "Nada aquí");
        add("These are the same folder", "Son la misma carpeta");
        add("Very large folders were cut short; some results may be missing", "Las carpetas muy grandes se recortaron; pueden faltar resultados");
        add("Show in panel", "Mostrar en panel");
        add("Update Aura Explorer on the other device to find copies", "Actualiza Aura Explorer en el otro equipo para buscar copias");
        add("They go to the Trash of %s.", "Van a la Papelera de %s.");
        add("Copy it to this phone to open it", "Cópialo a este teléfono para abrirlo");
        add("Getting %s", "Trayendo %s");
        add("Save your changes to %s?", "¿Guardar tus cambios en %s?");
        add("The other device is not connected", "El otro dispositivo no está conectado");
        add("Other device", "Otro dispositivo");
        add("Connect to Wi-Fi or turn on the hotspot first", "Conéctate a una Wi-Fi o activa el punto de acceso");
        add("Not enough space", "No hay espacio suficiente");
        add("Copied. Some originals were kept because not everything could be moved.", "Copiado. Se conservaron algunos originales porque no todo se pudo mover.");
        add("A folder already uses that name", "Ya hay una carpeta con ese nombre");
        add("CONNECT", "CONECTAR");
        add("Another phone", "Otro teléfono");
        add("Show a code here, scan it with the other phone, and each one sees the other's files.", "Muestra un código aquí, escanéalo con el otro teléfono y cada uno verá los archivos del otro.");
        add("Show my code", "Mostrar mi código");
        add("Show %s in a panel", "Mostrar %s en un panel");
        add("On the other phone open Aura, choose Connect a PC or phone, and scan this. Use the same Wi-Fi or this phone's hotspot.", "En el otro teléfono abre Aura, elige Conectar PC o teléfono y escanea esto. Usen la misma Wi-Fi o el punto de acceso de este teléfono.");
        add("Copy code", "Copiar código");
        add("Let the other phone change files", "Permitir que el otro teléfono cambie archivos");
        add("Stop", "Detener");
        add("Browse in one list", "Ver en una sola lista");
        add("A computer, or a phone showing its code", "Una computadora, o un teléfono mostrando su código");
        add("1.  On the computer, open Aura Explorer for Windows.\n2.  Use the same Wi-Fi on both.\n3.  Scan the code on its screen.", "1.  En la computadora, abre Aura Explorer para Windows.\n2.  Usa la misma Wi-Fi en ambos.\n3.  Escanea el código de su pantalla.");
        add("Point at the code on the other screen", "Apunta al código de la otra pantalla");
        add("Extracting %s", "Extrayendo %s");
        add("Undo", "Deshacer");
        add("Now playing", "Sonando ahora");
        add("Play or pause", "Reproducir o pausar");
        add("Next song", "Siguiente canción");
        add("Stop music", "Detener la música");
        add("Could not put it back", "No se pudo devolver");
        add("Cannot create Trash", "No se puede crear la Papelera");
        add("Clear finished", "Limpiar terminadas");
        add("Nothing yet. Copies, moves and ZIPs appear here.", "Aún no hay nada. Aquí aparecen las copias, movimientos y ZIP.");
        add("Waiting", "En espera");
        add("Failed", "Falló");
        add("Free, with everything included", "Gratis, con todo incluido");
        add("Compact", "Compacta");
        add("List", "Lista");
        add("Small", "Pequeña");
        add("Medium", "Mediana");
        add("Large", "Grande");
        add("Manage each device's files from the other. You can go back and keep using the phone.", "Maneja los archivos de cada equipo desde el otro. Puedes volver y seguir usando el teléfono.");
        add("Browse the computer's files", "Ver los archivos de la PC");
        add("Top", "Inicio");
        add("End", "Final");
        add("Wrap: on", "Ajuste: sí");
        add("Wrap: off", "Ajuste: no");
        add("%d lines · %d words", "%d líneas · %d palabras");
        add("Replace", "Reemplazar");
        add("%d replaced", "%d reemplazados");
        add("Find in text", "Buscar en el texto");
        add("Find", "Buscar");
        add("Replace with", "Reemplazar con");
        add("too large", "demasiado grande");
        add("The computer is not connected", "La PC no está conectada");
        add("Speed", "Velocidad");
        add("Fit", "Ajustar");
        add("Unlock", "Desbloquear");
        add("PC FILES", "ARCHIVOS DE LA PC");
        add("Computer", "PC");
        add("Loading…", "Cargando…");
        add("This folder is empty", "Esta carpeta está vacía");
        add("The computer did not share its files. Update the computer program and allow the phone to browse it.", "La PC no compartió sus archivos. Actualiza el programa de la PC y permite que el teléfono la explore.");
        add("To phone", "Al teléfono");
        add("Now open the folder you want and press Paste", "Ahora abre la carpeta que quieras y toca Pegar");
        add("Paste %d from phone", "Pegar %d del teléfono");
        add("New folder", "Nueva carpeta");
        add("They go to the computer's Recycle Bin.", "Van a la Papelera de reciclaje de la PC.");
        add("Copying to %s", "Copiando a %s");
        add("Sending %s", "Enviando %s");
        add("To the computer", "A la PC");
        add("Cannot create the Trash", "No se puede crear la Papelera");
        add("%d results", "%d resultados");
        add("%d folder", "%d carpeta");
        add("%d folders", "%d carpetas");
        add("%d file", "%d archivo");
        add("%d files", "%d archivos");
        add("and %d more", "y %d más");
        add("Change view", "Cambiar vista");
        add("Close panel", "Cerrar panel");
        add("RENAME %d ITEMS", "RENOMBRAR %d");
        add("Match case", "Distinguir mayúsculas");
        add("That expression is not valid", "Esa expresión no es válida");
        add("%d names are repeated or not valid", "%d nombres repetidos o no válidos");
        add("Rename %d", "Renombrar %d");
        add("Renamed %d items", "%d elementos renombrados");
        add("New name (optional), e.g. Trip {n}", "Nombre nuevo (opcional), ej. Viaje {n}");
        add("Add before", "Añadir antes");
        add("Add after", "Añadir después");
        add("Extension", "Extensión");
        add("Both", "Ambos");
        add("As is", "Igual");
        add("lower", "minúsculas");
        add("UPPER", "MAYÚSCULAS");
        add("Title", "Título");
        add("Could not delete", "No se pudo borrar");
        add("No address", "Sin dirección");
        add("The file changed while copying", "El archivo cambió mientras se copiaba");
        add("Could not save the file", "No se pudo guardar el archivo");
        add("Not Aura Explorer", "No es Aura Explorer");
        add("Bad message", "Mensaje no válido");
        add("Some names cannot be used", "Algunos nombres no se pueden usar");
        add("Cannot open this folder", "No se puede abrir esta carpeta");
        add("Could not create the folder", "No se pudo crear la carpeta");
        add("Not found", "No encontrado");
        add("Cannot put a folder inside itself", "No se puede meter una carpeta dentro de sí misma");
        add("Could not move", "No se pudo mover");
        add("Unknown request: update the app and the computer program", "Pedido desconocido: actualiza la app y el programa de la PC");
        add("That transfer is no longer open", "Esa transferencia ya no está abierta");
        add("Changes are turned off on the other device", "Los cambios están desactivados en el otro equipo");
        add("Not allowed", "No permitido");
        add("Could not connect. Aura must be open on the computer.", "No se pudo conectar. Aura debe estar abierto en la computadora.");
        add("no answer: another network, or the Windows firewall", "sin respuesta: otra red, o el firewall de Windows");
        add("answered, but Aura is not open there", "respondió, pero Aura no está abierto allí");
        add("the code is old: scan it again", "el código es antiguo: escanéalo otra vez");
        add("could not be reached from this network", "no se puede llegar desde esta red");
        add("Add the computer's address", "Agregar la dirección de la computadora");
        add("Address of the computer (Tailscale shows it)", "Dirección de la computadora (la muestra Tailscale)");
        add("That is not an address", "Eso no es una dirección");
        add("Keep a folder on this phone", "Guardar una carpeta en este celular");
        add("Keep this folder", "Guardar esta carpeta");
        add("Keep on this phone", "Guardar en este celular");
        add("It will be kept in Aura Sync, on this phone", "Quedará en Aura Sync, en este celular");
        add("Choose a folder", "Elige una carpeta");
        add("That folder is already kept", "Esa carpeta ya está guardada");
        add("Kept on this phone", "Guardado en este celular");
        add("On this phone. It updates when the computer is connected.", "En este celular. Se actualiza cuando la computadora está conectada.");
        add("Open %s", "Abrir %s");
        add("Stop keeping %s", "Dejar de guardar %s");
        add("The copies stay on this phone and on the computer.", "Las copias quedan en este celular y en la computadora.");
        add("Could not update:", "No se pudo actualizar:");
        add("Copying…", "Copiando…");
        add("Up to date at %s", "Al día a las %s");
        add("Up to date at %s, except %d:", "Al día a las %s, excepto %d:");
        add("Kept folder %s", "Carpeta guardada %s");
        add("Received %d, sent %d", "Recibidos %d, enviados %d");
        add("Tags", "Etiquetas");
        add("New tag", "Etiqueta nueva");
        add("Important", "Importante");
        add("Personal", "Personal");
        add("Hold a file or folder and choose Tags.", "Mantén presionado un archivo o carpeta y elige Etiquetas.");
        add("Upload to %s", "Subir a %s");
        add("Uploaded to %s", "Subido a %s");
        add("Could not upload to %s; it will be tried again", "No se pudo subir a %s; se intentará otra vez");
        add("Cloud", "Nube");
        add("Connect Dropbox", "Conectar Dropbox");
        add("Disconnect Dropbox", "Desconectar Dropbox");
        add("Connect Google Drive", "Conectar Google Drive");
        add("Disconnect Google Drive", "Desconectar Google Drive");
        add("Also upload automatic backups", "Subir también las copias automáticas");
        add("Once only: at dropbox.com/developers/apps create an app (Scoped access, App folder), allow files.content.write under Permissions, and copy its App key.", "Solo una vez: en dropbox.com/developers/apps crea una app (Scoped access, App folder), activa files.content.write en Permissions y copia su App key.");
        add("Once only: at console.cloud.google.com turn on the Drive API, and create an OAuth client of type \"TVs and Limited Input devices\". Publish the app so the sign-in does not expire weekly.", "Solo una vez: en console.cloud.google.com activa la Drive API y crea un cliente OAuth de tipo \"TVs and Limited Input devices\". Publica la app para que la sesión no venza cada semana.");
        add("Open page", "Abrir página");
        add("I have the key", "Ya tengo la clave");
        add("I have the client", "Ya tengo el cliente");
        add("Paste the code Dropbox shows", "Pega el código que muestra Dropbox");
        add("Go to %s and type this code:", "Entra a %s y escribe este código:");
        add("Copy code and open", "Copiar código y abrir");
        add("Disconnect this account? What is already there stays.", "¿Desconectar esta cuenta? Lo que ya está allí se queda.");
        add("Connected", "Conectado");
    }
}
