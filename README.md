# Queimimaro Strike — APK Android

A estrutura Android e o sistema de atualização automática do jogo já estão configurados neste repositório.

## Falta enviar o HTML do jogo

O arquivo desta versão deve ficar neste caminho exato:

`game/index.html`

No GitHub pelo navegador do celular:
1. Abra este repositório: https://github.com/queimimaro-coder/Jogo
2. Toque em **Add file** → **Upload files**.
3. Envie o arquivo `Queimimaro_Strike_0.61_Otimizacao.html` e coloque-o na pasta `game`, com o nome `index.html`.
4. Faça commit na branch `main`.

O arquivo enviado nesta conversa tem cerca de 21,98 MB. O GitHub permite upload de até 25 MiB por arquivo pelo navegador: https://docs.github.com/pt/repositories/working-with-files/managing-files/adding-a-file-to-a-repository

## Gerar o APK

Depois que `game/index.html` estiver no repositório, o GitHub Actions executará **Construir APK do Queimimaro Strike**. O APK será publicado em **Actions** como artefato e em **Releases** como `app-debug.apk`.

## Atualizações futuras

O aplicativo guarda uma cópia local do HTML. Ao abrir, verifica `game/version.json`, baixa uma nova versão quando o `versionCode` aumentar e confere o SHA-256 antes de aplicá-la. A atualização do conteúdo não exige reinstalar o APK; se o jogo estiver aberto, ele oferece a opção de reiniciar agora ou aplicar na próxima abertura.

Para publicar uma atualização, substitua `game/index.html` e faça commit na branch `main`. O workflow atualiza o manifesto e recompila o APK automaticamente.

**Importante:** o repositório precisa continuar público para que o app instalado consiga consultar os arquivos de atualização. O jogo também depende de bibliotecas e modelos servidos pela internet.
