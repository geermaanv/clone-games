// Entrena el evaluador de threes-coach por diferencias temporales (red de n-tuplas, TC learning).
// V(tablero) = puntos que se espera sumar desde ahí. Este juego no muestra la próxima carta,
// así que la decisión promedia las cartas posibles, igual que Coach.kt.
// Uso: g++ -O3 -march=native -pthread train.cpp -o train && ./train <segundos> <salida.bin>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <random>
#include <string>
#include <thread>
#include <vector>
using namespace std;

// Rango: 0 vacío, 1, 2, 3=carta 3, 4=6, 5=12, ... 14=6144.
typedef array<uint8_t, 16> Board;
static const int CAP = 12; // rangos 11+ comparten entrada: 768 en adelante
static int cells[4][4][4]; // dir, línea, posición desde la pared
static float SCORE[16];
// El juego repone lo que falta: el peso de cada carta es su tope menos las que hay antes de deslizar.
// Ajustado con 150 jugadas de dos videos; ver README.
static const int LIMIT[4] = {0, 4, 5, 4};
static void chances(const Board& b, float* p) {
    int n[4] = {}; for (int v : b) if (v < 4) n[v]++;
    float sum = 0;
    for (int h = 1; h <= 3; h++) sum += p[h] = max(LIMIT[h] - n[h], 0);
    if (sum == 0) for (int h = 1; h <= 3; h++) sum += p[h] = LIMIT[h];
    for (int h = 1; h <= 3; h++) p[h] /= sum;
}

static inline bool fits(int a, int b) { return (a + b == 3 && a && b) || (a >= 3 && a == b); }
static inline int joined(int a, int b) { return a < 3 ? 3 : min(a + 1, 14); }

// Cada carta va hasta la pared o hasta chocar y se une como mucho una vez por jugada. Devuelve las líneas con
// lugar en el borde opuesto, por donde puede entrar la carta nueva. Entra aunque nada se haya movido, así que
// la dirección es imposible solo si devuelve 0.
static int slide(const Board& b, int dir, Board& out) {
    int open = 0;
    for (int l = 0; l < 4; l++) {
        const int* c = cells[dir][l];
        int row[4] = {}, n = 0; bool fresh = false;
        for (int i = 0; i < 4; i++) {
            int v = b[c[i]];
            if (!v) continue;
            if (n && !fresh && fits(row[n - 1], v)) { row[n - 1] = joined(row[n - 1], v); fresh = true; }
            else { row[n++] = v; fresh = false; }
        }
        for (int i = 0; i < 4; i++) out[c[i]] = row[i];
        if (n < 4) open |= 1 << l;
    }
    return open;
}
static float score(const Board& b) { float s = 0; for (int v : b) s += SCORE[v]; return s; }

static const vector<vector<int>> PATTERNS = {
    {0, 1, 2, 3}, {4, 5, 6, 7}, {0, 1, 4, 5}, {1, 2, 5, 6}, {5, 6, 9, 10}, {0, 1, 2, 4, 5, 6}, {4, 5, 6, 8, 9, 10}};
struct Net {
    vector<vector<float>> w, e, a;
    vector<vector<vector<int>>> at;
    int n = 0;
    Net() {
        for (auto& p : PATTERNS) {
            size_t size = 1;
            for (size_t i = 0; i < p.size(); i++) size *= CAP;
            w.emplace_back(size, 0.f); e.emplace_back(size, 0.f); a.emplace_back(size, 0.f);
            vector<vector<int>> sym;
            for (int s = 0; s < 8; s++) {
                vector<int> m;
                for (int c : p) {
                    int r = c / 4, k = c % 4;
                    if (s & 1) k = 3 - k;
                    if (s & 2) r = 3 - r;
                    if (s & 4) swap(r, k);
                    m.push_back(r * 4 + k);
                }
                sym.push_back(m);
            }
            at.push_back(sym);
            n += 8;
        }
    }
    static inline size_t index(const Board& b, const vector<int>& m) {
        size_t x = 0;
        for (int c : m) x = x * CAP + min<int>(b[c], CAP - 1);
        return x;
    }
    float value(const Board& b) const {
        float v = 0;
        for (size_t p = 0; p < w.size(); p++) for (auto& m : at[p]) v += w[p][index(b, m)];
        return v;
    }
    void learn(const Board& b, float err) {
        for (size_t p = 0; p < w.size(); p++) for (auto& m : at[p]) {
            size_t i = index(b, m);
            float rate = a[p][i] > 0 ? fabsf(e[p][i]) / a[p][i] : 1.f;
            w[p][i] += rate * err / n;
            e[p][i] += err; a[p][i] += fabsf(err);
        }
    }
};
static Net net;

struct Game {
    mt19937_64 rng;
    Board b;
    int pick(int n) { return rng() % n; }
    int draw() {
        float p[4]; chances(b, p);
        float x = (rng() >> 40) / float(1 << 24);
        for (int h = 1; h < 3; h++) if ((x -= p[h]) < 0) return h;
        return p[3] > 0 ? 3 : p[2] > 0 ? 2 : 1;
    }
    void start() {
        b.fill(0);
        vector<int> pos(16);
        for (int i = 0; i < 16; i++) pos[i] = i;
        shuffle(pos.begin(), pos.end(), rng);
        b[pos[0]] = 1; b[pos[1]] = 2; // la partida empieza solo con un 1 y un 2
    }
    int best() {
        int choice = -1; float top = -1e30f, chance[4]; chances(b, chance);
        for (int d = 0; d < 4; d++) {
            Board s; int m = slide(b, d, s);
            if (!m) continue;
            float q = 0; int k = 0;
            for (int l = 0; l < 4; l++) if (m >> l & 1) {
                Board t = s;
                for (int h = 1; h <= 3; h++) { if (chance[h] == 0) continue; t[cells[d][l][3]] = h; q += chance[h] * (SCORE[h] + net.value(t)); }
                k++;
            }
            q = q / k + score(s);
            if (q > top) { top = q; choice = d; }
        }
        return choice;
    }
    void play(int d) {
        int card = draw();
        Board s; int m = slide(b, d, s);
        int lines[4], k = 0;
        for (int l = 0; l < 4; l++) if (m >> l & 1) lines[k++] = l;
        s[cells[d][lines[pick(k)]][3]] = card;
        b = s;
    }
    // Principiante: busca más espacio y una de cada cuatro veces desliza a cualquier lado. -1 si no puede.
    int novice() {
        int choice = -1, want = -1; bool random = pick(4) == 0;
        for (int d = 0; d < 4; d++) {
            Board s; if (!slide(b, d, s)) continue;
            int w = pick(1000); if (!random) for (int v : s) w += v ? 0 : 1000;
            if (w > want) { want = w; choice = d; }
        }
        return choice;
    }
};

int main(int argc, char** argv) {
    int seconds = atoi(argv[1]);
    for (int l = 0; l < 4; l++) for (int i = 0; i < 4; i++) {
        cells[0][l][i] = l * 4 + i; cells[1][l][i] = l * 4 + 3 - i;
        cells[2][l][i] = i * 4 + l; cells[3][l][i] = (3 - i) * 4 + l;
    }
    for (int v = 3; v < 16; v++) SCORE[v] = powf(3, v - 2);
    auto t0 = chrono::steady_clock::now();
    auto elapsed = [&] { return chrono::duration<double>(chrono::steady_clock::now() - t0).count(); };
    atomic<long> games{0};
    atomic<double> total{0};
    atomic<long> tops[16]{};
    vector<thread> pool;
    for (int t = 0; t < 4; t++) pool.emplace_back([&, t] {
        Game g; g.rng.seed(1000 + t);
        vector<Board> path;
        while (elapsed() < seconds) {
            g.start(); path.clear();
            // La mitad de las partidas arranca desde un tablero desordenado, como los que hay que juzgar.
            if (g.pick(2)) for (int k = g.pick(90), d; k > 0 && (d = g.novice()) >= 0; k--) g.play(d);
            for (int d; (d = g.best()) >= 0;) { g.play(d); path.push_back(g.b); }
            float after = 0; // desde el tablero final no se suma nada más
            for (int i = (int)path.size() - 1; i >= 0; i--) {
                if (i + 1 < (int)path.size()) after = score(path[i + 1]) - score(path[i]) + net.value(path[i + 1]);
                net.learn(path[i], after - net.value(path[i]));
            }
            float s = score(g.b);
            tops[*max_element(g.b.begin(), g.b.end())]++;
            for (double o = total; !total.compare_exchange_weak(o, o + s);) {}
            if (++games % 20000 == 0) {
                printf("%.0fs %ld partidas, media %.0f |", elapsed(), (long)games, total / 20000);
                for (int v = 8; v < 15; v++) printf(" %d:%.1f%%", 3 << (v - 3), tops[v] / 200.0);
                puts(""); fflush(stdout);
                total = 0; for (auto& x : tops) x = 0;
            }
        }
    });
    for (auto& t : pool) t.join();

    // Formato: por patrón, float32 escala + int16 pesos (little endian).
    FILE* f = fopen(argv[2], "wb");
    for (auto& w : net.w) {
        float top = 1e-6f;
        for (float x : w) top = max(top, fabsf(x));
        float scale = top / 32767;
        fwrite(&scale, 4, 1, f);
        for (float x : w) { int16_t q = (int16_t)lrintf(x / scale); fwrite(&q, 2, 1, f); }
    }
    fclose(f);
}
