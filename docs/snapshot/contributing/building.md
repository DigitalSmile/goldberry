### Linux

SDL needs the PipeWire development headers to build its audio and camera
drivers. On Debian or Ubuntu, run `sudo apt install libpipewire-0.3-dev`.
On Fedora or RHEL, run `sudo dnf install pipewire-devel`.

If you installed the headers in a local directory, add the directory
containing `libpipewire-0.3.pc` and `libspa-0.2.pc` to `PKG_CONFIG_PATH`
in the shell or IDE that runs Gradle. Check both tools in that environment.

```sh
pkg-config --modversion libpipewire-0.3
./gradlew :native:libgoldberry:checkToolchain
```
