extern int twice(int value);

int count(int value, int (*increment)(int)) {
    return increment(twice(value));
}
