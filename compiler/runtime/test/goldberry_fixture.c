static const int table[] = {71, 82, 93};

int goldberry_abi_version(void) { return 71; }
int goldberry_layout_count(void) { return sizeof(table) / sizeof(table[0]); }
const void *goldberry_layout_table(void) { return table; }
void goldberry_prefer_gtk_backend(const char *name) { (void)name; }
