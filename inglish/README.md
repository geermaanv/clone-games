# inglish

App Android personal para pasar de B1 a B2 hablando: repaso oral de errores propios, charla de 10 minutos con un tutor por voz y corrección breve al final.

## Uso

1. Instalar `inglish.apk` (Android 12 o superior).
2. En **Ajustes**, cargar una API key de Gemini y los intereses. La key se cifra en el teléfono; nunca va en el repo ni en el APK.
3. Instalar en Android las voces de inglés y español si faltan (Ajustes del sistema → Texto a voz).

## Cómo funciona

- **Charla** (`TalkService`): servicio de micrófono en primer plano, sigue con la pantalla apagada. Habla con `gemini-live-1` por WebSocket. Cada sesión apunta a una función B2 distinta (`Prompts.kt`).
- **Corrección** (`GeminiApi.analyze`): usa el audio del usuario además de la transcripción. Devuelve de 0 a 3 tarjetas: hasta 2 errores y 1 mejora de nivel. Se descartan las de confianza menor a 0,7.
- **Repaso** (`Fsrs`): FSRS-6 con intervalos mínimos de un día y tope de 10 tarjetas diarias. La IA propone la calificación y el usuario puede cambiarla.
- **Datos** (`Store`): SQLite local. El audio de una charla se borra cuando termina su análisis; si el análisis falla, queda pendiente y se reintenta desde el inicio.

## Compilar y probar

```bash
gradle testDebugUnitTest assembleDebug
```

Los tests dejan capturas de cada pantalla en `app/build/screenshots`.

## Firma estable

Todas las apps del repositorio se firman en CI con la misma clave, así se actualizan sin desinstalar ni perder datos. La clave está en los secrets `CLONE_GAMES_KEYSTORE_BASE64` y `CLONE_GAMES_KEYSTORE_PASSWORD`, con alias `inglish`. No commitear el archivo.
