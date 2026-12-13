/*
 * JNI front end for ciadpi (ByeDPI).
 *
 * The proxy runs inside the app process: jniStartProxy() blocks until the
 * proxy stops, so Kotlin calls it on a background thread. jniStopProxy()
 * asks the listening socket to shut down.
 */
#include <errno.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

/* Defined in byedpi/proxy.c. */
extern int server_fd;

/* ciadpi entry point (byedpi/main.c). */
extern int main(int argc, char *argv[]);

/* ciadpi tries to detach from the terminal; not possible in an app process. */
int __wrap_daemon(int nochdir, int noclose) {
    (void) nochdir;
    (void) noclose;
    errno = EPERM;
    return -1;
}

JNIEXPORT jint JNICALL
Java_com_freedpi_proxy_core_byedpi_ByeDpiNative_nativeStart(JNIEnv *env, jobject thiz, jobjectArray args) {
    (void) thiz;
    int argc = args != NULL ? (*env)->GetArrayLength(env, args) : 0;
    if (argc <= 0) {
        return -1;
    }

    char **argv = (char **) calloc((size_t) argc + 1, sizeof(char *));
    if (argv == NULL) {
        return -1;
    }

    for (int i = 0; i < argc; i++) {
        jstring arg = (jstring) (*env)->GetObjectArrayElement(env, args, i);
        if (arg == NULL) {
            goto cleanup;
        }
        const char *chars = (*env)->GetStringUTFChars(env, arg, NULL);
        if (chars != NULL) {
            argv[i] = strdup(chars);
            (*env)->ReleaseStringUTFChars(env, arg, chars);
        }
        (*env)->DeleteLocalRef(env, arg);
        if (argv[i] == NULL) {
            goto cleanup;
        }
    }

    server_fd = -1;
    int result = main(argc, argv);
    server_fd = -1;

cleanup:
    for (int i = 0; i < argc; i++) {
        free(argv[i]);
    }
    free(argv);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_freedpi_proxy_core_byedpi_ByeDpiNative_nativeStop(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    if (server_fd >= 0) {
        return shutdown(server_fd, SHUT_RDWR);
    }
    return -1;
}
