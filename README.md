# Steam Guard Manager Android

Aplicativo experimental Android (Kotlin + Jetpack Compose) com geração **offline** de códigos Steam Guard para chaves já existentes, importação de `.maFile`, pesquisa e backup criptografado.

## Compilar APK no GitHub

Abra a aba **Actions**, selecione **Build Android APK** e execute **Run workflow**. Após a compilação, baixe o artefato `SteamGuardManager-debug-apk`, que contém `app-debug.apk`. A primeira compilação também é iniciada ao enviar o workflow.

## Limitações

**Este projeto não faz login com usuário e senha Steam, não ativa um novo autenticador e não confirma trocas.** É necessário importar um `shared_secret` válido de um autenticador já configurado. Não suba arquivos `.maFile`, senhas ou backups ao GitHub, mesmo em repositórios privados.

Este aplicativo não é afiliado à Valve/Steam. O APK é um build de debug; não é uma versão de produção auditada.
