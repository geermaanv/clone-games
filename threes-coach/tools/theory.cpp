// Mide cuánto suma cada regla práctica: juega partidas eligiendo solo por esas reglas, sin evaluador.
// Uso: g++ -O3 -march=native -pthread theory.cpp -o theory && ./theory
#define main train_main
#include "train.cpp"
#undef main

enum { MERGES, PAIRS, TRAPPED, CORNER, NEXTTO, ENTRY, MOVES, F };
static void rate(const Board& b, const Board& s, int dir, int m, double* f) {
    int top = *max_element(s.begin(), s.end()), tiles = 0, before = 0;
    fill(f, f + F, 0.0);
    for (int v : b) before += v > 0;
    for (int i = 0; i < 16; i++) {
        int v = s[i]; if (!v) continue;
        tiles++;
        int r = i / 4, c = i % 4; bool shut = true;
        auto look = [&](int x, bool count) {
            if (!x) { shut = false; return; }
            if (fits(v, x)) { shut = false; }
            else if (x <= max(v, 3)) shut = false;
            if (count && v >= 3 && x >= 3 && abs(v - x) == 1) f[NEXTTO]++;
        };
        if (r) look(s[i - 4], false);
        if (r < 3) look(s[i + 4], true);
        if (c) look(s[i - 1], false);
        if (c < 3) look(s[i + 1], true);
        for (int k = c + 1; k < 4; k++) if (s[r * 4 + k]) { f[PAIRS] += fits(v, s[r * 4 + k]); break; }
        for (int k = r + 1; k < 4; k++) if (s[k * 4 + c]) { f[PAIRS] += fits(v, s[k * 4 + c]); break; }
        if (shut) f[TRAPPED]--;
    }
    f[MERGES] = before - tiles;
    f[CORNER] = top >= 5 && (s[0] == top || s[3] == top || s[12] == top || s[15] == top);
    // Peor caso: la carta nueva (1 o 2) entra pegada a una carta grande.
    int n = 0; double bad = 0;
    for (int l = 0; l < 4; l++) if (m >> l & 1) {
        int cell = cells[dir][l][3], r = cell / 4, c = cell % 4; n++;
        for (int x : {r ? s[cell - 4] : 0, r < 3 ? s[cell + 4] : 0, c ? s[cell - 1] : 0, c < 3 ? s[cell + 1] : 0}) bad += x >= 5;
    }
    f[ENTRY] = -bad / n;
    f[MOVES] = s != b;
}
struct Result { double mean, median, p384; };
static Result run(const array<double, F>& w, int games, int seed) {
    vector<float> all(games); atomic<int> todo{0}, big{0}; vector<thread> pool;
    for (int t = 0; t < 4; t++) pool.emplace_back([&] {
        for (int i; (i = todo++) < games;) {
            Game g; g.rng.seed(seed * 100003 + i); g.start();
            while (true) {
                int pickd = -1; double top = -1e18;
                for (int d = 0; d < 4; d++) {
                    Board s; int m = slide(g.b, d, s); if (!m) continue;
                    double f[F], v = g.pick(1000) * 1e-6; rate(g.b, s, d, m, f);
                    for (int k = 0; k < F; k++) v += w[k] * f[k];
                    if (v > top) { top = v; pickd = d; }
                }
                if (pickd < 0) break;
                g.play(pickd);
            }
            all[i] = score(g.b); big += *max_element(g.b.begin(), g.b.end()) >= 10;
        }
    });
    for (auto& t : pool) t.join();
    double sum = 0; for (float x : all) sum += x;
    sort(all.begin(), all.end());
    return {sum / games, all[games / 2], 100.0 * big / games};
}
int main() {
    for (int l = 0; l < 4; l++) for (int i = 0; i < 4; i++) {
        cells[0][l][i] = l * 4 + i; cells[1][l][i] = l * 4 + 3 - i;
        cells[2][l][i] = i * 4 + l; cells[3][l][i] = (3 - i) * 4 + l;
    }
    for (int v = 3; v < 16; v++) SCORE[v] = powf(3, v - 2);
    auto show = [](const char* n, array<double, F> w) {
        Result r = run(w, 8000, 1); printf("%-34s media %6.0f  mediana %6.0f  llega a 384: %4.1f%%\n", n, r.mean, r.median, r.p384); fflush(stdout);
    };
    show("al azar", {});
    show("solo unir lo mas posible", {1});
    show("solo esquina", {0, 0, 0, 1});
    // Búsqueda de los mejores pesos con validación en semillas distintas.
    mt19937_64 rng(3); normal_distribution<double> z;
    array<double, F> best{1, 1, 1, 1, 1, .5, 1}; double top = run(best, 3000, 2).median;
    for (int k = 0; k < 90; k++) {
        auto w = best; double step = k < 45 ? .6 : .25;
        for (double& x : w) x *= exp(step * z(rng));
        double v = run(w, 3000, 2).median;
        if (v > top) { top = v; best = w; }
    }
    printf("pesos: unir %.2f, pares listos %.2f, no encerrar %.2f, esquina %.2f, vecinas consecutivas %.2f, entrada %.2f, mover algo %.2f\n",
           best[0], best[1], best[2], best[3], best[4], best[5], best[6]);
    show("todas las reglas", best);
    const char* names[] = {"sin unir", "sin pares listos", "sin no encerrar", "sin esquina", "sin vecinas consecutivas", "sin cuidar la entrada", "sin evitar jugadas vacias"};
    for (int k = 0; k < F; k++) { auto w = best; w[k] = 0; show(names[k], w); }
    show("unir + pares listos", {best[0], best[1]});
    show("unir + pares + vecinas", {best[0], best[1], 0, 0, best[4]});
}
