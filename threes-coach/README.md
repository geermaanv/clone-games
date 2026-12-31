# Threes Coach

Clon Android del [Threes de Odd Nugget Studio](https://play.google.com/store/apps/details?id=com.oddnuggetstudio.threes)
que registra cada jugada y muestra qué errores te cuestan más.

## Qué hace

- **Jugar:** después de un error grave, la app muestra cómo estaba el tablero, qué carta entró y cómo quedó, con la
  opción de deshacer (se puede apagar). Se puede deshacer hasta el comienzo: el error queda registrado, al repetir
  entra la misma carta y la partida no cuenta para el récord. La partida se retoma si se cierra la app.
- **Aprender:** hábitos ordenados por puntos perdidos en las últimas 10 partidas, con la regla que corrige el primero.
  También avisa si hay una dirección que casi no usás y que era la mejor en muchos errores.
- **Repasar:** cada partida jugada a jugada, con el tablero antes y después, la carta que entró y la jugada que convenía.
  Desde cualquier jugada se puede seguir jugando y comparar el puntaje con el de la primera vez. No cuenta para el
  récord, y la partida que estaba en curso queda esperando.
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

### Reparto de cartas

El fabricante no lo documenta. En los videos el juego repone lo que falta: el peso de cada carta es un tope menos las
que ya hay en el tablero antes de deslizar. Los topes que mejor ajustan son 4 para el 1, 5 para el 2 y 4 para el 3.

- Con 4 o más treses en el tablero no entró ningún 3 en 52 jugadas; con cuatro 1, ningún 1 en 10.
- Entraron 63 unos, 63 doses y 24 treses; el modelo espera 57,7, 63,1 y 29,2.
- Nunca entró una carta mayor que 3, con hasta un 96 en el tablero. Más allá de 96 no hay datos.

## Cómo juzga una jugada

`assets/coach.bin` estima cuántos puntos quedan por sumar desde un tablero. Se entrenó jugando contra sí mismo, sin ver
la próxima carta. Para cada dirección, `Coach.kt` promedia las cartas y casillas de entrada posibles y la mejor
respuesta. El costo es la diferencia con la mejor dirección.

`tools/validate.cpp` lo comprueba simulando unas 200 partidas desde cada opción, con 60 a 200 jugadas de principiante
por fila. Las partidas simuladas usan el mismo evaluador para jugar, así que no es una prueba independiente:

| Costo estimado | Resultó peor al simular | Pérdida simulada |
|---|---|---|
| 0 a 2% | 62% | 2,0% |
| 2 a 5% | 55% | -0,4% |
| 5 a 10% | 62% | 3,8% |
| 10 a 15% | 57% | 2,4% |
| 15 a 20% | 65% | 5,5% |
| 20 a 30% | 79% | 9,5% |
| más de 20% | 88% | 37,8% |

Por eso la app marca error leve desde 15% y grave desde 20%. El porcentaje estimado exagera la pérdida real: sirve para
ordenar errores, no como medida exacta.

El motivo de cada error es una heurística: elige el rasgo del tablero que más distingue tu jugada de la recomendada.

## Cuánto vale cada regla práctica

`tools/theory.cpp` juega 8.000 partidas por estrategia, decidiendo solo con reglas simples y sin mirar jugadas futuras:

| Estrategia | Media | Mediana |
|---|---|---|
| Al azar | 265 | 210 |
| Solo unir lo más posible | 531 | 420 |
| Unir y dejar uniones listas | 2.351 | 2.514 |
| Todas las reglas | 3.259 | 3.060 |
| Todas, sin dejar uniones listas | 909 | 729 |
| Todas, sin unir | 1.115 | 978 |
| Todas, sin cuidar la entrada de la carta nueva | 2.411 | 2.562 |
| Todas, sin mantener la más alta en una esquina | 3.305 | 3.072 |

El evaluador, jugando 2.000 partidas con una restricción cada vez:

| Restricción | Media | Mediana |
|---|---|---|
| Ninguna | 43.144 | 29.352 |
| Mayor fija arriba a la izquierda | 39.538 | 27.864 |
| Nunca abajo si hay otra | 23.128 | 21.033 |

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
