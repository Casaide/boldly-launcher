/* Android's libc has no thread cancellation; git only turns it off around a fork. */
#ifdef __ANDROID__
#include <pthread.h>
#ifndef PTHREAD_CANCEL_DISABLE
#define PTHREAD_CANCEL_ENABLE 0
#define PTHREAD_CANCEL_DISABLE 1
static inline int pthread_setcancelstate(int s, int *old) { (void)s; if (old) *old = PTHREAD_CANCEL_ENABLE; return 0; }
#endif
#endif
