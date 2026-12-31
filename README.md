# Clone Games (Android / Pixel 8)

Colección de clones fieles de clásicos en **Kotlin + Jetpack Compose** (100% nativos y offline), compilados automáticamente en GitHub Actions.

## Descargar e instalar en Pixel 8
Entrá desde tu Pixel 8 a **[Releases](https://github.com/geermaanv/clone-games/releases/latest)** y descargá el APK que quieras instalar:

1. **`tengen-tetris-1989.apk`** — **Tetris de Tengen / Atari (NES / Family Game, 1989)**
   - Tablero `10×20`, rotación Atari/Tengen con *wall-kick* de 1 casilla a la izquierda, sin Ghost Piece / Hard Drop / Hold.
   - Subida de nivel cada 30 líneas, Level (0–15), Handicap (0–5), Next (ON/OFF con `SELECT`).
   - Sintetizador nativo `AudioTrack` estilo NES 2A03 con **Bradinsky**, **Kalinka**, **Troika** y **Loginska**.

2. **`threes-clone.apk`** — **Threes! (2014)**
   - Deslizamiento interactivo 1:1 (*peek-and-slide*) de a 1 casilla con vista previa en vivo antes de soltar.
   - Reglas exactas: `1 + 2 = 3`, luego `3 + 3 = 6`, `6 + 6 = 12`… con mazo balanceado de 12 cartas y cartas bonus (`+`) a partir de 48.
   - Fórmula de puntaje oficial ($3^{k+1}$), guardado automático de partida, vibración háptica y sintetizador cálido tipo marimba/Rhodes.

3. **`threes-coach.apk`** — **Threes (Odd Nugget Studio) con entrenador**
   - Mismo juego que la versión de Odd Nugget: sin aviso de la próxima carta y con el puntaje recién al final.
   - Registra cada jugada, calcula cuántos puntos costó, explica el motivo y arma ejercicios con tus propios errores. Ver [`threes-coach/`](threes-coach/README.md).

4. **`inglish.apk`** — **Práctica oral de inglés B1 → B2** (no es un juego; requiere internet y una API key propia de Gemini). Ver [`inglish/`](inglish/README.md).
