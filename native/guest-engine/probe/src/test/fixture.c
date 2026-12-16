#include <stdlib.h>
#include <string.h>

/* Check the actual C view of argv, including an empty and a UTF-8 argument. */
int main(int argc, char **argv) {
    if (argc != 4 || argv[argc] != NULL || strcmp(argv[0], "fixture") != 0 ||
        strcmp(argv[1], "two words") != 0 || strcmp(argv[2], "") != 0) {
        return 1;
    }
    if (strcmp(argv[3], "exit") == 0) {
        exit(24);
    }
    return strcmp(argv[3], "\xce\xbb") == 0 ? 23 : 2;
}
