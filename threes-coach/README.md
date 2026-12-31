# Threes Coach

Clon Android del [Threes de Odd Nugget Studio](https://play.google.com/store/apps/details?id=com.oddnuggetstudio.threes)
que registra cada jugada y muestra qué errores te cuestan más.

## Qué hace

- **Jugar:** deslizar con vista previa bajo el dedo. Si una jugada es un error grave, avisa debajo del tablero sin
  interrumpir (se puede apagar). La partida se retoma si se cierra la app.
- **Aprender:** hábitos ordenados por puntos perdidos en las últimas 10 partidas, con la regla que corrige el primero.
- **Repasar:** cada partida jugada a jugada, con tu flecha, la recomendada, el costo y el motivo.
- **Practicar:** tus errores más caros como ejercicios. Los resueltos no vuelven a aparecer.
- **Exportar:** el registro completo en CSV. Todo queda en el teléfono, sin cuenta ni red.

## Reglas

Reconstruidas cuadro por cuadro de dos videos de partidas reales. Las 150 jugadas que se pudieron leer completas están en
`app/src/test/resources/video.csv` y la prueba `replaysOriginalGame` las reproduce.

- Empieza solo con un 1 y un 2. No muestra la próxima carta y el puntaje aparece recién al final.
- Las cartas se deslizan hasta la pared o hasta chocar con otra.
- 1 + 2 = 3; desde 3, se unen las iguales. Cada carta se une como mucho una vez por jugada: 3 3 6 da 6 6.
- La carta nueva entra por el borde opuesto, en cualquier fila o columna con lugar, se haya movido o no.
- **Deslizar cuenta aunque nada se mueva:** igual entra una carta. La partida termina con el tablero lleno y sin uniones.
- Un 3 vale 3 puntos, un 6 vale 9, un 12 vale 27 y así. Los 1 y 2 no suman.

Estimado: en las 155 cartas de los videos entraron 66 unos, 65 doses y 24 treses, y ninguna mayor. La app usa 3/7, 3/7 y 1/7.

## Cómo juzga una jugada

`assets/coach.bin` estima cuántos puntos quedan por sumar desde un tablero. Se entrenó jugando contra sí mismo, sin ver
la próxima carta. Para cada dirección, `Coach.kt` promedia las cartas y casillas de entrada posibles y la mejor
respuesta. El costo es la diferencia con la mejor dirección.

`tools/validate.cpp` lo comprueba con 60 jugadas de principiante por fila, simulando 220 partidas desde cada opción. Las
partidas simuladas usan el mismo evaluador para jugar, así que no es una prueba independiente:

| Costo estimado | Resultó peor al simular | Pérdida simulada |
|---|---|---|
| 0 a 2% | 48% | 0,1% |
| 2 a 5% | 48% | -0,2% |
| 5 a 10% | 60% | 2,8% |
| 10 a 20% | 67% | 5,3% |
| más de 20% | 92% | 34,0% |

Por eso la app marca error leve desde 10% y grave desde 20%. Por debajo, la diferencia es demasiado chica para corregirla.

El motivo de cada error es una heurística: elige el rasgo del tablero que más distingue tu jugada de la recomendada.

## Cuánto vale cada regla práctica

`tools/theory.cpp` juega 4.000 partidas por estrategia, decidiendo solo con reglas simples:

| Estrategia | Mediana de puntos |
|---|---|
| Al azar | 228 |
| Solo unir lo más posible | 429 |
| Todas las reglas | 2.577 |
| Todas, sin dejar uniones listas | 534 |
| Todas, sin unir | 573 |
| Todas, sin cuidar la entrada de la carta nueva | 1.308 |
| Todas, sin esquina | 1.341 |

## Compilar y probar

```bash
gradle testDebugUnitTest assembleDebug
```

Las capturas de las pantallas quedan en `app/build/screenshots`.

## Reentrenar el evaluador

```bash
cd tools
g++ -O3 -march=native -pthread train.cpp -o train && ./train 1080 ../app/src/main/assets/coach.bin
g++ -O3 -march=native -pthread validate.cpp -o validate && ./validate ../app/src/main/assets/coach.bin ../app/src/test/resources/coach.csv
```
