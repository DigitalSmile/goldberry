#include <stdint.h>
#include <stdlib.h>
#include <string.h>

uint32_t gb_engine_abi_version(void) {
    const char *version = getenv("GB_FIXTURE_ABI");
    return version ? (uint32_t) atoi(version) : 1;
}

uint32_t gb_engine_capabilities(void) {
    return (1 << 1) | (1 << 3); /* x86_64 and TCG */
}

/* Check the actual C view of argv, including an empty and a UTF-8 argument. */
int32_t gb_engine_run(int32_t argc, char **argv) {
    if (argc != 4 || argv[argc] != NULL || strcmp(argv[0], "fixture") != 0 ||
        strcmp(argv[1], "two words") != 0 || strcmp(argv[2], "") != 0) {
        return 1;
    }
    if (strcmp(argv[3], "exit") == 0) {
        exit(24);
    }
    return strcmp(argv[3], "\xce\xbb") == 0 ? 23 : 2;
}
