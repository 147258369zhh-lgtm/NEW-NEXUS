# Native JavaScript Runtime

The QuickJS JNI wrapper, Kotlin runtime and compatibility script are adapted from
[Operit](https://github.com/AAswordman/Operit), revision
`16cffb98f52a11dc77bd0a789ffa0b01ed398ee4`, under LGPL-3.0.
Their license is in `LICENSE-LGPL-3.0.txt`; its incorporated GPL terms are in
`LICENSE-GPL-3.0.txt`. These components are not relicensed under the app's license.

QuickJS is vendored at Bellard upstream revision
`e585640ffa2cf88ce7c2d587583c6fe15928ec2f` under its MIT license in
`src/main/cpp/quickjs/LICENSE`. The source archive SHA-256 is
`56d9d9d7e206ea77a1a0badc560536e455d50639db6c0cc6e6ca8a8c5a12d47f`.

Nexo adaptations: pinned/offline native build, runtime memory/stack limits,
restricted host dispatch in an isolated Android service. No upstream Java
reflection bridge is exposed to plugins. Sources and build instructions are
distributed with this repository so this library can be modified and rebuilt.
