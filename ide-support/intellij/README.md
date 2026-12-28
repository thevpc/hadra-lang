# HadraLang IntelliJ Plugin (`hl4idea`)

IntelliJ plugin providing HadraLang (`.hl`) support through the standalone
HadraLang LSP server (`net.thevpc.hl:hadra-lsp-server`).

## Build

From `hadra-lang/`:

```bash
mvn -pl ide-support/intellij package
```

The installable archive is written to:

```
ide-support/intellij/target/hl4idea-1.2.0.0-plugin.zip
```

Install it with **Settings | Plugins | Install Plugin from Disk...**
(IntelliJ 2025.3+).

The build resolves the IntelliJ Platform module artifacts from the JetBrains
Maven repositories using `idea.version` and the matching build number
`idea.build` in `pom.xml`; no local IntelliJ installation is required.

## LSP server

By default the plugin starts the server through Nuts:

```sh
nuts -B -y net.thevpc.hl:hadra-lsp-server#1.2.0.0 --stdio
```

Make sure the server is installed first:

```bash
mvn -pl ide-support/lsp-hadra install
```

Optional overrides:

- `-Dhadra.lsp.server=/path/to/hadra-lsp-server-1.2.0.0-all.jar` or `HADRA_LSP_SERVER`
  → launches the jar directly with `java -jar`
- `-Dhadra.nuts=/path/to/nuts` or `HADRA_NUTS`
- `-Dhadra.offline=true` or `HADRA_OFFLINE=true`
