/*
 * rxssh_asan_test — драйвер для прогона rxssh под AddressSanitizer.
 *
 * Запускает исполняемый файл rxssh (собранный с -fsanitize=address) как «удалённую
 * оболочку» rsync: поднимает абстрактный Unix-сокет, ждёт подключения, проверяет
 * заголовок «RXS1 <токен>» и список аргументов, затем проксирует данные в обе стороны.
 * Сценарии: обычный обмен, пустые и длинные аргументы, много аргументов, границы имени
 * сокета и токена, отсутствие сервера, ранний разрыв, неблокирующий stdin, фаззинг
 * случайных наборов аргументов. Сообщения ASan в stderr считаются ошибкой.
 *
 * Сборка и запуск — tools/run_rxssh_asan.sh. Код инструмента, не приложения.
 */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <unistd.h>

static int g_fail = 0;
static char g_err[512];
static size_t g_errlen = 0;

#define FAIL(...) do { fprintf(stderr, "FAIL: " __VA_ARGS__); fprintf(stderr, "\n"); g_fail = 1; } while (0)

/* Заголовок сокета: sun_path[0] = 0 (абстрактное пространство имён), дальше имя. */
static int make_server(const char *name) {
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) return -1;
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    size_t n = strlen(name);
    memcpy(addr.sun_path + 1, name, n);
    socklen_t len = (socklen_t) (offsetof(struct sockaddr_un, sun_path) + 1 + n);
    if (bind(fd, (struct sockaddr *) &addr, len) != 0) { close(fd); return -1; }
    if (listen(fd, 4) != 0) { close(fd); return -1; }
    return fd;
}

static int accept_wait(int lfd, int ms) {
    struct pollfd p;
    p.fd = lfd; p.events = POLLIN; p.revents = 0;
    if (poll(&p, 1, ms) <= 0) return -1;
    return accept(lfd, NULL, NULL);
}

/* Чтение ровно n байт (с таймаутом по poll); 0 — успех, -1 — ошибка/обрыв. */
static int read_full(int fd, void *buf, size_t n) {
    char *p = buf;
    while (n > 0) {
        struct pollfd pfd;
        pfd.fd = fd; pfd.events = POLLIN; pfd.revents = 0;
        int r = poll(&pfd, 1, 10000);
        if (r <= 0) return -1;
        ssize_t k = read(fd, p, n);
        if (k <= 0) return -1;
        p += k; n -= (size_t) k;
    }
    return 0;
}


/* Запуск rxssh: argv[0]=exe, argv[1]=сокет, argv[2]=токен, далее аргументы. */
struct child {
    pid_t pid;
    int in;   /* пишем в stdin ребёнка */
    int out;  /* читаем stdout ребёнка */
    int err;  /* читаем stderr ребёнка */
};

static int start_child(struct child *c, const char *exe, char **argv) {
    int in_pipe[2], out_pipe[2], err_pipe[2];
    if (pipe(in_pipe) || pipe(out_pipe) || pipe(err_pipe)) return -1;
    pid_t pid = fork();
    if (pid < 0) return -1;
    if (pid == 0) {
        dup2(in_pipe[0], STDIN_FILENO);
        dup2(out_pipe[1], STDOUT_FILENO);
        dup2(err_pipe[1], STDERR_FILENO);
        for (int i = 0; i < 2; i++) {
            close(in_pipe[i]); close(out_pipe[i]); close(err_pipe[i]);
        }
        execv(exe, argv);
        _exit(127);
    }
    close(in_pipe[0]); close(out_pipe[1]); close(err_pipe[1]);
    c->pid = pid; c->in = in_pipe[1]; c->out = out_pipe[0]; c->err = err_pipe[0];
    return 0;
}

/* Ждём выхода ребёнка; stderr читаем и проверяем на сообщения ASan. */
static int finish_child(struct child *c, int *asan_hit) {
    char buf[4096];
    size_t total = 0;
    for (;;) {
        ssize_t k = read(c->err, buf, sizeof(buf));
        if (k <= 0) break;
        if (memmem(buf, (size_t) k, "AddressSanitizer", 16) != NULL ||
            memmem(buf, (size_t) k, "ERROR: ", 7) != NULL) {
            *asan_hit = 1;
        }
        total += (size_t) k;
        if (total > (1u << 20)) break;
        size_t copy = (size_t) k < sizeof(g_err) - g_errlen ? (size_t) k : sizeof(g_err) - g_errlen;
        if (copy > 0) { memcpy(g_err + g_errlen, buf, copy); g_errlen += copy; }
    }
    int st = 0;
    waitpid(c->pid, &st, 0);
    close(c->in); close(c->out); close(c->err);
    if (WIFSIGNALED(st)) return 128 + WTERMSIG(st);
    return WEXITSTATUS(st);
}

/* Сценарий: сервер принимает соединение, проверяет заголовок и аргументы, гоняет данные. */
struct result { int code; int asan; int connected; int attempts; };

static struct result run_case_once(const char *exe, const char *sockname, const char *token,
                                   char **args, int nargs, int echo_bytes, int nonblock_stdin,
                                   int close_early, int no_server) {
    struct result res = { 0, 0, 0, 1 };
    g_errlen = 0;
    int lfd = -1;
    if (!no_server) {
        lfd = make_server(sockname);
        if (lfd < 0) { FAIL("сервер сокета %s не создан", sockname); res.code = -1; return res; }
    }
    /* Собираем argv для rxssh. */
    char *argv[1024];
    int n = 0;
    argv[n++] = (char *) exe;
    argv[n++] = (char *) sockname;
    argv[n++] = (char *) token;
    for (int i = 0; i < nargs && n < 1020; i++) argv[n++] = args[i];
    argv[n] = NULL;

    struct child c;
    if (start_child(&c, exe, argv) != 0) { FAIL("запуск %s", exe); if (lfd >= 0) close(lfd); res.code = -1; return res; }

    if (no_server) {
        res.code = finish_child(&c, &res.asan);
        res.connected = 1; /* подключение не ожидается */
        return res;
    }

    /* Ждём подключения, но не дольше 20 с; если процесс завершился раньше — выходим сразу. */
    int cfd = -1;
    for (int waited = 0; waited < 20000 && cfd < 0; waited += 200) {
        cfd = accept_wait(lfd, 200);
        if (cfd >= 0) break;
        siginfo_t si;
        memset(&si, 0, sizeof(si));
        if (waitid(P_PID, (id_t) c.pid, &si, WEXITED | WNOHANG | WNOWAIT) == 0 && si.si_pid != 0) break;
    }
    if (cfd < 0) {
        close(lfd);
        res.connected = 0;
        res.code = finish_child(&c, &res.asan);
        return res;
    }
    res.connected = 1;

    /* Заголовок «RXS1 <токен>\n». */
    char want[512];
    int wl = snprintf(want, sizeof(want), "RXS1 %s\n", token);
    if (wl <= 0 || (size_t) wl >= sizeof(want)) wl = 0;
    char got[512];
    size_t gl = 0;
    int bad_header = 0;
    while (wl > 0 && gl + 1 < sizeof(got)) {
        struct pollfd pfd;
        pfd.fd = cfd; pfd.events = POLLIN; pfd.revents = 0;
        if (poll(&pfd, 1, 5000) <= 0) break;
        /* По одному байту: read может захватить и начало списка аргументов. */
        ssize_t k = read(cfd, got + gl, 1);
        if (k <= 0) break;
        gl += (size_t) k;
        got[gl] = 0;
        if (gl >= (size_t) wl) break;
    }
    if (wl > 0) {
        if (gl != (size_t) wl || memcmp(got, want, (size_t) wl) != 0) bad_header = 1;
    }

    int args_ok = 1;
    if (!bad_header) {
        /* Аргументы: [длина u32][байты]..., конец — длина 0. */
        for (int i = 0; i < nargs && args_ok; i++) {
            uint8_t lenb[4];
            if (read_full(cfd, lenb, 4) != 0) { args_ok = 0; break; }
            uint32_t len = ((uint32_t) lenb[0] << 24) | ((uint32_t) lenb[1] << 16) |
                           ((uint32_t) lenb[2] << 8) | (uint32_t) lenb[3];
            if (len != strlen(args[i])) { args_ok = 0; break; }
            if (len > 0) {
                char *tmp = malloc(len);
                if (tmp == NULL) { args_ok = 0; break; }
                if (read_full(cfd, tmp, len) != 0 || memcmp(tmp, args[i], len) != 0) args_ok = 0;
                free(tmp);
            }
        }
        if (args_ok) {
            uint8_t lenb[4];
            if (read_full(cfd, lenb, 4) != 0 || lenb[0] || lenb[1] || lenb[2] || lenb[3]) args_ok = 0;
        }
    }

    if (close_early) {
        close(cfd);
        res.code = finish_child(&c, &res.asan);
        close(lfd);
        return res;
    }

    /* Обмен данными: stdin ребёнка → сокет (проверяем в сервере) и сокет → stdout ребёнка. */
    if (echo_bytes > 0 && args_ok && !bad_header) {
        if (nonblock_stdin) {
            int fl = fcntl(c.in, F_GETFL, 0);
            fcntl(c.in, F_SETFL, fl | O_NONBLOCK);
        }
        char *buf = malloc((size_t) echo_bytes);
        if (buf == NULL) { FAIL("нет памяти"); }
        for (int i = 0; i < echo_bytes; i++) buf[i] = (char) ('A' + (i % 26));

        /* Клиент → сервер: пишем в stdin порциями, читаем из сокета. */
        int sent = 0, got_back = 0;
        while (got_back < echo_bytes) {
            if (sent < echo_bytes) {
                int part = echo_bytes - sent;
                if (part > 16384) part = 16384;
                ssize_t k = write(c.in, buf + sent, (size_t) part);
                if (k > 0) sent += (int) k;
                else if (k < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) { usleep(1000); continue; }
                else break;
            }
            struct pollfd pfd;
            pfd.fd = cfd; pfd.events = POLLIN; pfd.revents = 0;
            if (poll(&pfd, 1, 10000) <= 0) break;
            ssize_t k = read(cfd, buf + got_back, (size_t) (echo_bytes - got_back));
            if (k <= 0) break;
            got_back += (int) k;
        }
        for (int i = 0; i < got_back; i++) {
            if (buf[i] != (char) ('A' + (i % 26))) { FAIL("данные клиент→сервер искажены на %d", i); break; }
        }
        if (got_back != echo_bytes) FAIL("клиент→сервер: получено %d из %d", got_back, echo_bytes);

        /* Сервер → клиент: пишем в сокет, читаем из stdout. */
        int sent2 = 0, got2 = 0;
        while (got2 < echo_bytes) {
            if (sent2 < echo_bytes) {
                ssize_t k = write(cfd, buf + sent2, (size_t) (echo_bytes - sent2));
                if (k > 0) sent2 += (int) k;
                else if (k < 0 && errno == EINTR) continue;
                else break;
            }
            struct pollfd pfd;
            pfd.fd = c.out; pfd.events = POLLIN; pfd.revents = 0;
            if (poll(&pfd, 1, 10000) <= 0) break;
            ssize_t k = read(c.out, buf + got2, (size_t) (echo_bytes - got2));
            if (k <= 0) break;
            got2 += (int) k;
        }
        if (got2 != echo_bytes) FAIL("сервер→клиент: получено %d из %d", got2, echo_bytes);
        free(buf);
    }

    if (!args_ok || bad_header) {
        /* Для сценариев отказа (длинный токен и т. п.) ребёнок сам закрывает сокет. */
        close(cfd);
        res.code = finish_child(&c, &res.asan);
        close(lfd);
        return res;
    }

    /* Конец ввода: закрываем stdin (rxssh делает shutdown сокета), потом закрываем сокет. */
    close(c.in);
    c.in = -1;
    shutdown(cfd, SHUT_WR);
    close(cfd);
    res.code = finish_child(&c, &res.asan);
    c.in = -1;
    close(lfd);
    return res;
}

/*
 * Повтор сценария: на эмуляторе ASan изредка падает ещё до main. Причина — область
 * аллокатора ASan (0x600000000000) иногда перекрывает случайный адрес, по которому
 * загружен исполняемый файл, и отображение аллокатора затирает её. Это не относится
 * к rxssh, поэтому сценарий перезапускается (до 12 раз). Сообщения ASan и падение
 * после подключения не повторяются.
 */
static struct result run_case(const char *exe, const char *sockname, const char *token,
                              char **args, int nargs, int echo_bytes, int nonblock_stdin,
                              int close_early, int no_server) {
    struct result r = { 0, 0, 0, 1 };
    for (int attempt = 1; attempt <= 12; attempt++) {
        r = run_case_once(exe, sockname, token, args, nargs, echo_bytes, nonblock_stdin,
                          close_early, no_server);
        r.attempts = attempt;
        int retryable = !r.asan && r.code >= 129 && r.code <= 192 && (!r.connected || no_server);
        if (!retryable) break;
    }
    if (!r.asan && r.code >= 129 && r.code <= 192 && (!r.connected || no_server)) {
        FAIL("процесс rxssh завершился сигналом %d при запуске (%s)", r.code - 128, sockname);
    }
    return r;
}

static char *dup_str(const char *s) {
    char *p = strdup(s);
    if (p == NULL) { fprintf(stderr, "нет памяти\n"); exit(2); }
    return p;
}

static char *random_str(int maxlen, unsigned int *seed) {
    int len = (int) (rand_r(seed) % (unsigned int) (maxlen + 1));
    char *p = malloc((size_t) len + 1);
    if (p == NULL) { fprintf(stderr, "нет памяти\n"); exit(2); }
    for (int i = 0; i < len; i++) p[i] = (char) (1 + (rand_r(seed) % 255));
    p[len] = 0;
    return p;
}

static void report(const char *name, struct result r, int expect_code) {
    if (r.asan) { printf("FAIL %s: сообщение ASan\n", name); g_fail = 1; return; }
    if (expect_code >= 0 && r.code != expect_code) {
        printf("FAIL %s: код %d, ожидался %d\n", name, r.code, expect_code);
        if (g_errlen > 0) printf("  stderr: %.*s\n", (int) g_errlen, g_err);
        g_fail = 1;
        return;
    }
    if (r.attempts > 1) printf("PASS %s (код %d, запусков %d)\n", name, r.code, r.attempts);
    else printf("PASS %s (код %d)\n", name, r.code);
}

int main(int argc, char **argv) {
    if (argc < 2) {
        fprintf(stderr, "использование: %s <путь к rxssh под ASan> [итераций фаззинга]\n", argv[0]);
        return 2;
    }
    signal(SIGPIPE, SIG_IGN);
    signal(SIGALRM, SIG_DFL);
    alarm(300);

    const char *exe = argv[1];
    int fuzz_iters = argc > 2 ? atoi(argv[2]) : 50;

    struct result r;

    /* 1. Обычный обмен: два аргумента, 100 КиБ в обе стороны. */
    {
        char *args[] = { dup_str("rsync"), dup_str("--server --sender -logDtpre.iLsfxC .") };
        r = run_case(exe, "rxsync-asan-basic", "0123456789abcdef", args, 2, 100 * 1024, 0, 0, 0);
        report("basic", r, 0);
    }

    /* 2. Пустой аргумент. */
    {
        char *args[] = { dup_str(""), dup_str("x") };
        r = run_case(exe, "rxsync-asan-empty", "tok", args, 2, 1024, 0, 0, 0);
        report("empty-arg", r, 0);
    }

    /* 3. Длинный аргумент (64 КиБ). */
    {
        char *big = malloc(65536 + 1);
        memset(big, 'Z', 65536);
        big[65536] = 0;
        char *args[] = { big };
        r = run_case(exe, "rxsync-asan-bigarg", "tok", args, 1, 1024, 0, 0, 0);
        report("long-arg-64k", r, 0);
    }

    /* 4. Много аргументов (200). */
    {
        char *args[200];
        for (int i = 0; i < 200; i++) args[i] = dup_str("argument-with-some-text");
        r = run_case(exe, "rxsync-asan-many", "tok", args, 200, 1024, 0, 0, 0);
        report("many-args", r, 0);
    }

    /* 5. Граница имени сокета: 106 символов — можно, 107 — отказ. */
    {
        char name_ok[128];
        memset(name_ok, 's', 106); name_ok[106] = 0;
        char *args[] = { dup_str("a") };
        r = run_case(exe, name_ok, "tok", args, 1, 1024, 0, 0, 0);
        report("sock-name-106", r, 0);

        char name_long[128];
        memset(name_long, 's', 107); name_long[107] = 0;
        /* Имя слишком длинное: rxssh отказывает до подключения, сервер не нужен. */
        r = run_case(exe, name_long, "tok", args, 1, 0, 0, 0, 1);
        report("sock-name-107", r, 255);
    }

    /* 6. Граница токена: 250 символов — можно, 255 — отказ. */
    {
        char tok_ok[260], tok_long[260];
        memset(tok_ok, 't', 249); tok_ok[249] = 0;
        memset(tok_long, 't', 250); tok_long[250] = 0;
        char *args[] = { dup_str("a") };
        /* «RXS1 <токен>\n» должно влезть в 256 байт: токен до 249 символов. */
        r = run_case(exe, "rxsync-asan-tok-ok", tok_ok, args, 1, 1024, 0, 0, 0);
        report("token-249", r, 0);
        r = run_case(exe, "rxsync-asan-tok-long", tok_long, args, 1, 0, 0, 0, 0);
        report("token-250", r, 255);
    }

    /* 7. Сервера нет: подключиться некуда. */
    {
        char *args[] = { dup_str("a") };
        r = run_case(exe, "rxsync-asan-no-server", "tok", args, 1, 0, 0, 0, 1);
        report("no-server", r, 255);
    }

    /* 8. Сервер закрывает сокет сразу после заголовка и аргументов. */
    {
        char *args[] = { dup_str("a") };
        r = run_case(exe, "rxsync-asan-close-early", "tok", args, 1, 0, 0, 1, 0);
        report("close-early", r, 0);
    }

    /* 9. Неблокирующий stdin: запись идёт через EAGAIN/poll. */
    {
        char *args[] = { dup_str("a") };
        r = run_case(exe, "rxsync-asan-nonblock", "tok", args, 1, 200 * 1024, 1, 0, 0);
        report("nonblock-stdin", r, 0);
    }

    /* 10. Фаззинг: случайные наборы аргументов. */
    {
        unsigned int seed = 20261229u;
        int bad = 0;
        int restarts = 0;
        for (int it = 0; it < fuzz_iters; it++) {
            int nargs = 1 + (int) (rand_r(&seed) % 39);
            char *args[64];
            int k = nargs;
            if (k > 60) k = 60;
            for (int i = 0; i < k; i++) args[i] = random_str(4096, &seed);
            char sock[64], tok[300];
            snprintf(sock, sizeof(sock), "rxsync-asan-fuzz-%d", it % 1000);
            int tlen = (int) (rand_r(&seed) % 250);
            for (int i = 0; i < tlen; i++) tok[i] = (char) ('a' + (rand_r(&seed) % 26));
            tok[tlen] = 0;
            r = run_case(exe, sock, tok, args, k, 2048, 0, 0, 0);
            if (r.attempts > 1) restarts++;
            if (r.asan || r.code != 0) {
                printf("FAIL fuzz-%d: код %d, ASan %d, запусков %d\n", it, r.code, r.asan, r.attempts);
                g_fail = 1;
                bad++;
                break;
            }
            for (int i = 0; i < k; i++) free(args[i]);
        }
        if (bad == 0) {
            if (restarts > 0) printf("PASS fuzz (%d наборов, повторов запуска: %d)\n", fuzz_iters, restarts);
            else printf("PASS fuzz (%d наборов)\n", fuzz_iters);
        }
    }

    printf(g_fail ? "ИТОГ: есть ошибки\n" : "ИТОГ: все сценарии пройдены\n");
    return g_fail ? 1 : 0;
}
