#ifdef _WIN32
__declspec(dllexport)
#endif
int gb_fixture_next(void) {
    static int calls;
    return ++calls;
}
