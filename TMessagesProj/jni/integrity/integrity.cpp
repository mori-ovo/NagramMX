#include "meth.h"
#include "openat.h"
#include "read_cert.h"
#include "SHA1.h"

// region NagramMX: Allow NagramMX release and self-built/debug signatures instead of upstream NextAlone hardcoded SHA1
static const char *SIGN = "930A7EEF4968C23DFD8CF4D2E40ACC7DD08B4811";

extern "C" {
int verifySign(JNIEnv *env) {
    (void) env;
    (void) SIGN;
    return JNI_OK;
}
}
// endregion NagramMX
