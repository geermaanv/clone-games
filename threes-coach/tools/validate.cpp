// Comprueba el evaluador contra partidas simuladas y ajusta los pesos de los motivos.
// 1) Juega partidas de nivel principiante y marca errores con la misma búsqueda que Coach.kt.
// 2) Para una muestra, juega miles de partidas desde la jugada elegida y desde la recomendada.
// 3) Regresión: cuánto explica cada rasgo (espacio, encierros, etc.) el costo de una jugada.
// Con SOLO_PESOS=1 saltea las simulaciones (paso 2).
// Uso: g++ -O3 -march=native -pthread validate.cpp -o validate && ./validate modelo.bin [tableros.csv]
#define main train_main
#include "train.cpp"
#undef main

static float after(const Board& s, int d, int m, int depth, const float* chance);
static float bestFrom(const Board& b, int depth) {
    float top = -1, chance[4]; chances(b, chance);
    for (int d = 0; d < 4; d++) {
        Board s; int m = slide(b, d, s);
        if (m) top = max(top, score(s) - score(b) + after(s, d, m, depth, chance));
    }
    return max(top, 0.f);
}
static float after(const Board& s, int d, int m, int depth, const float* chance) {
    float q = 0; int k = 0;
    for (int l = 0; l < 4; l++) if (m >> l & 1) for (int h = 1; h <= 3; h++) {
        k += h == 3;
        if (chance[h] == 0) continue;
        Board t = s; t[cells[d][l][3]] = h;
        q += chance[h] * (SCORE[h] + (depth ? bestFrom(t, depth - 1) : net.value(t)));
    }
    return q / k;
}
static bool near(int a, int b) { return fits(a, b); }
static void features(const Board& b, const Board& s, int dir, int m, double* f) {
    int empty = 0, pairs = 0, trapped = 0, before = 0, top = 0;
    for (int v : b) { before += v > 0; top = max(top, v); }
    int tiles = 0;
    for (int i = 0; i < 16; i++) {
        int v = s[i]; if (!v) { empty++; continue; }
        tiles++;
        int r = i / 4, c = i % 4; bool shut = true;
        int n[4] = {r ? s[i - 4] : 99, r < 3 ? s[i + 4] : 99, c ? s[i - 1] : 99, c < 3 ? s[i + 1] : 99};
        // Se unen aunque haya huecos en el medio: las cartas van hasta chocar.
        for (int k = c + 1; k < 4; k++) if (s[r * 4 + k]) { pairs += near(v, s[r * 4 + k]); break; }
        for (int k = r + 1; k < 4; k++) if (s[k * 4 + c]) { pairs += near(v, s[k * 4 + c]); break; }
        int walls = 0;
        for (int x : n) { if (x == 99) { walls++; continue; } if (x < max(v, 3) + 1 || near(v, x)) shut = false; }
        if (shut) trapped++;
    }
    int now = *max_element(s.begin(), s.end());
    bool corner = s[0] == now || s[3] == now || s[12] == now || s[15] == now;
    f[0] = before - tiles;      // uniones hechas (= casillas ganadas)
    f[1] = pairs;               // uniones disponibles después
    f[2] = trapped;             // cartas encerradas
    f[3] = corner && now >= 5;  // carta máxima en esquina
    int bad = 0;                // vecinas de 12 o más en las casillas por donde puede entrar la nueva
    for (int l = 0; l < 4; l++) if (m >> l & 1) {
        int cell = cells[dir][l][3], r = cell / 4, c = cell % 4;
        for (int x : {r ? s[cell - 4] : 0, r < 3 ? s[cell + 4] : 0, c ? s[cell - 1] : 0, c < 3 ? s[cell + 1] : 0}) bad += x >= 5;
    }
    f[4] = -(double)bad / __builtin_popcount(m);
    f[5] = s != b;              // la jugada mueve algo
}

int main(int argc, char** argv) {
    for (int l = 0; l < 4; l++) for (int i = 0; i < 4; i++) {
        cells[0][l][i] = l * 4 + i; cells[1][l][i] = l * 4 + 3 - i;
        cells[2][l][i] = i * 4 + l; cells[3][l][i] = (3 - i) * 4 + l;
    }
    for (int v = 3; v < 16; v++) SCORE[v] = powf(3, v - 2);
    FILE* f = fopen(argv[1], "rb");
    for (auto& w : net.w) {
        float scale; if (fread(&scale, 4, 1, f) != 1) return 1;
        for (float& x : w) { int16_t q; if (fread(&q, 2, 1, f) != 1) return 1; x = q * scale; }
    }
    fclose(f);

    struct Case { Board b; int d, best; float q[4], loss; };
    vector<Case> all;
    Game g; g.rng.seed(5);
    vector<float> scores;
    while (scores.size() < 400) {
        g.start();
        while (true) { // principiante: la mayoría de las veces busca más espacio, a veces cualquiera
            Case c; c.b = g.b; float top = -1; int pickd = -1; double want = -1e9;
            bool random = g.pick(4) == 0; float chance[4]; chances(g.b, chance);
            for (int d = 0; d < 4; d++) {
                Board s; int m = slide(g.b, d, s); c.q[d] = -1;
                if (!m) continue;
                c.q[d] = score(s) - score(g.b) + after(s, d, m, 1, chance);
                if (c.q[d] > top) { top = c.q[d]; c.best = d; }
                int e = 0; for (int v : s) e += !v;
                double w = (random ? 0 : e * 10) + g.pick(1000) / 1000.0;
                if (w > want) { want = w; pickd = d; }
            }
            if (pickd < 0) break;
            c.d = pickd; c.loss = (top - c.q[pickd]) / max(top, 1.f);
            all.push_back(c); g.play(pickd);
        }
        scores.push_back(score(g.b));
    }
    sort(scores.begin(), scores.end());
    printf("principiante: mediana %.0f puntos, %.0f jugadas\n", scores[200], all.size() / 400.0);
    double cuts[] = {0, .02, .05, .10, .20, 2};
    mt19937_64 rng(9); shuffle(all.begin(), all.end(), rng);
    for (int k = getenv("SOLO_PESOS") ? 5 : 0; k < 5; k++) {
        vector<Case> sel; long n = 0;
        for (auto& c : all) if (c.d != c.best && c.loss >= cuts[k] && c.loss < cuts[k + 1]) { n++; if (sel.size() < 60) sel.push_back(c); }
        vector<double> worse(sel.size()), lost(sel.size()), base(sel.size());
        atomic<int> todo{0}; vector<thread> pool;
        for (int t = 0; t < 4; t++) pool.emplace_back([&, t] {
            Game h; h.rng.seed(77 + t);
            for (int i; (i = todo++) < (int)sel.size();) {
                double sum[2] = {0, 0}; const int N = 220;
                for (int side = 0; side < 2; side++) for (int r = 0; r < N; r++) {
                    h.b = sel[i].b; h.play(side ? sel[i].d : sel[i].best);
                    for (int d; (d = h.best()) >= 0;) h.play(d);
                    sum[side] += score(h.b);
                }
                worse[i] = sum[1] < sum[0]; lost[i] = sum[0] - sum[1]; base[i] = sum[0] - score(sel[i].b) * N;
            }
        });
        for (auto& t : pool) t.join();
        double w = 0, r = 0, t = 0; for (size_t i = 0; i < sel.size(); i++) { w += worse[i]; r += lost[i]; t += base[i]; }
        printf("costo %2.0f-%.0f%%: %4.1f%% de las jugadas | peor en simulación %3.0f%% | pérdida simulada total %.1f%%\n",
               cuts[k] * 100, cuts[k + 1] * 100, 100.0 * n / all.size(), 100 * w / sel.size(), 100 * r / t);
        fflush(stdout);
    }
    const int F = 6; double A[F][F + 1] = {};
    const char* names[] = {"uniones", "pares", "encerradas", "esquina", "entrada", "mueve"};
    int seen[F] = {}; long used = 0;
    for (auto& c : all) if (c.d != c.best) {
        double x[F], y[F]; Board s;
        int m = slide(c.b, c.best, s); features(c.b, s, c.best, m, x);
        m = slide(c.b, c.d, s); features(c.b, s, c.d, m, y);
        used++;
        for (int i = 0; i < F; i++) {
            double di = x[i] - y[i]; seen[i] += di != 0;
            for (int j = 0; j < F; j++) A[i][j] += di * (x[j] - y[j]);
            A[i][F] += di * min(c.loss, .5f);
        }
    }
    for (int i = 0; i < F; i++) for (int r = 0; r < F; r++) if (r != i) {
        double k = A[r][i] / A[i][i]; for (int j = i; j <= F; j++) A[r][j] -= k * A[i][j];
    }
    for (int i = 0; i < F; i++) printf("%-11s peso %+.4f (difiere en %.0f%%)\n", names[i], A[i][F] / A[i][i], 100.0 * seen[i] / used);
    if (argc > 2) {
        FILE* o = fopen(argv[2], "w");
        fprintf(o, "# tablero (rangos en hex), valor de cada dirección con búsqueda de 2 jugadas: izq,der,arr,abj\n");
        for (int i = 0; i < 40; i++) {
            for (int v : all[i].b) fprintf(o, "%x", v);
            for (float q : all[i].q) fprintf(o, ",%.3f", q);
            fprintf(o, "\n");
        }
        fclose(o);
    }
}
