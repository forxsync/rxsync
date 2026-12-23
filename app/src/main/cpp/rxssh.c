/*
 * rxssh — транспорт для rsync через SSH в Rxsync.
 *
 * rsync запускает этот исполняемый файл как «удалённую оболочку» (-e). Порядок аргументов,
 * который передаёт rsync 3.1.x:
 *   rxssh <имя сокета> <токен> [-l user] <host> <rsync_path> <опции сервера> . <аргументы...>
 * helper подключается к абстрактному Unix-сокету приложения, передаёт токен и аргументы,
 * а затем прозрачно проксирует stdin/stdout (протокол rsync). SSH-канал к серверу держит
 * приложение; сокет живёт только во время запуска, имя и токен случайные.
 *
 * В stdout helper пишет только данные rsync; служебные ошибки — в stderr.
 * Исходник — часть проекта Rxsync, лицензия GPL-3.0-only.
 */
#define _GNU_SOURCE
#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

/*
 * Запись всех байтов. Дескрипторы, унаследованные от rsync, могут быть
 * неблокирующими (rsync сам ставит O_NONBLOCK на свои каналы): при EAGAIN
 * ждём готовности на запись и продолжаем, а не считаем это обрывом.
 */
static int write_all(int fd, const void *buf, size_t len) {
    const uint8_t *p = (const uint8_t *) buf;
    while (len > 0) {
        ssize_t n = write(fd, p, len);
        if (n < 0) {
            if (errno == EINTR) continue;
            if (errno == EAGAIN || errno == EWOULDBLOCK) {
                struct pollfd w;
                w.fd = fd;
                w.events = POLLOUT;
                w.revents = 0;
                if (poll(&w, 1, -1) < 0 && errno != EINTR) return -1;
                continue;
            }
            return -1;
        }
        p += n;
        len -= (size_t) n;
    }
    return 0;
}

static int send_u32(int fd, uint32_t v) {
    uint8_t b[4];
    b[0] = (uint8_t) (v >> 24);
    b[1] = (uint8_t) (v >> 16);
    b[2] = (uint8_t) (v >> 8);
    b[3] = (uint8_t) v;
    return write_all(fd, b, 4);
}

int main(int argc, char **argv) {
    signal(SIGPIPE, SIG_IGN);

    if (argc < 4) {
        fprintf(stderr, "rxssh: не хватает аргументов\n");
        return 255;
    }
    const char *sock_name = argv[1];
    const char *token = argv[2];

    if (strlen(sock_name) == 0 || strlen(sock_name) >= sizeof(((struct sockaddr_un *) 0)->sun_path) - 1) {
        fprintf(stderr, "rxssh: недопустимое имя сокета\n");
        return 255;
    }

    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        fprintf(stderr, "rxssh: socket: %s\n", strerror(errno));
        return 255;
    }

    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    /* Абстрактное пространство имён: sun_path[0] = 0, далее имя. */
    memcpy(addr.sun_path + 1, sock_name, strlen(sock_name));
    socklen_t addr_len = (socklen_t) (offsetof(struct sockaddr_un, sun_path) + 1 + strlen(sock_name));

    if (connect(fd, (struct sockaddr *) &addr, addr_len) != 0) {
        fprintf(stderr, "rxssh: не удалось подключиться к приложению: %s\n", strerror(errno));
        close(fd);
        return 255;
    }

    /* Заголовок: "RXS1 <токен>\n". */
    char header[256];
    int hlen = snprintf(header, sizeof(header), "RXS1 %s\n", token);
    if (hlen <= 0 || (size_t) hlen >= sizeof(header)) {
        fprintf(stderr, "rxssh: недопустимый токен\n");
        close(fd);
        return 255;
    }
    if (write_all(fd, header, (size_t) hlen) != 0) {
        fprintf(stderr, "rxssh: отправка заголовка: %s\n", strerror(errno));
        close(fd);
        return 255;
    }

    /* На время передачи аргументов сокет блокирующий — write_all ждёт в poll. */
    /* Аргументы удалённой команды: [длина][байты]..., конец — длина 0. */
    for (int i = 3; i < argc; i++) {
        size_t len = strlen(argv[i]);
        if (send_u32(fd, (uint32_t) len) != 0 || (len > 0 && write_all(fd, argv[i], len) != 0)) {
            fprintf(stderr, "rxssh: отправка аргументов: %s\n", strerror(errno));
            close(fd);
            return 255;
        }
    }
    if (send_u32(fd, 0) != 0) {
        fprintf(stderr, "rxssh: отправка аргументов: %s\n", strerror(errno));
        close(fd);
        return 255;
    }

    /* Проксирование stdin → сокет и сокет → stdout. */
    static uint8_t buf_in[65536];
    static uint8_t buf_out[65536];
    int stdin_open = 1;
    int sock_open = 1;
    while (stdin_open || sock_open) {
        struct pollfd fds[2];
        int nfds = 0;
        if (stdin_open) {
            fds[nfds].fd = STDIN_FILENO;
            fds[nfds].events = POLLIN;
            fds[nfds].revents = 0;
            nfds++;
        }
        if (sock_open) {
            fds[nfds].fd = fd;
            fds[nfds].events = POLLIN;
            fds[nfds].revents = 0;
            nfds++;
        }
        int r = poll(fds, (nfds_t) nfds, -1);
        if (r < 0) {
            if (errno == EINTR) continue;
            break;
        }
        for (int i = 0; i < nfds; i++) {
            if (fds[i].revents == 0) continue;
            if (fds[i].fd == STDIN_FILENO) {
                ssize_t n = read(STDIN_FILENO, buf_in, sizeof(buf_in));
                if (n > 0) {
                    if (write_all(fd, buf_in, (size_t) n) != 0) {
                        stdin_open = 0;
                    }
                } else if (n == 0) {
                    stdin_open = 0;
                    shutdown(fd, SHUT_WR);
                } else if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) {
                    /* Неблокирующий stdin: данных пока нет, вернёмся к poll. */
                } else {
                    stdin_open = 0;
                    shutdown(fd, SHUT_WR);
                }
            } else {
                ssize_t n = read(fd, buf_out, sizeof(buf_out));
                if (n > 0) {
                    if (write_all(STDOUT_FILENO, buf_out, (size_t) n) != 0) {
                        sock_open = 0;
                        stdin_open = 0;
                    }
                } else if (n == 0) {
                    /* Удалённая сторона закрыла вывод: выходим, чтобы rsync увидел EOF. */
                    sock_open = 0;
                    stdin_open = 0;
                } else if (errno != EINTR) {
                    sock_open = 0;
                    stdin_open = 0;
                }
            }
        }
    }
    close(fd);
    return 0;
}
