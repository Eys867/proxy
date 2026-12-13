# jniLibs/arm64-v8a

Place here (not committed):

- `libbyedpi.so` — byedpi engine, 64-bit ARM.
- Optional: extra native libs needed by `libbox.aar` / `libv2ray.aar`
  if the AAR does not already bundle them.

Check the ELF architecture before adding a file:

```bash
file libbyedpi.so
# ELF 64-bit LSB shared object, ARM aarch64
```
