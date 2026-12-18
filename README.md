# Lead Scanner · Your Keys of Dubai

App Android (v1) que lê os comentários visíveis na tela do Instagram, TikTok, Facebook e YouTube enquanto você rola, classifica a intenção de compra e organiza os leads.

## O que a v1 faz

- **Leitura de tela** (Serviço de Acessibilidade): só lê o que está visível. Não clica, não rola, não curte e não envia nada.
- **Bolha flutuante** com o número de leads quentes na tela. Ao tocar nela, aparecem as opções:
  - Salvar leads desta tela
  - Capturar contato do perfil (WhatsApp, e-mail e link da bio)
  - Abrir Lead Scanner
- **Classificação local** em QUENTE, MORNO ou FRIO, em português, inglês, árabe e russo.
- **IA opcional**: com uma chave da API do Claude, cada lead recebe uma nota refinada e uma mensagem de abertura.
- **Leads salvos**: ligar, abrir o WhatsApp com a abertura, abrir o perfil, copiar ou excluir.
- **Exportar planilha** em CSV, que abre no Excel e no Google Sheets.
- **Diagnóstico**: envia os textos da última tela lida, para ajustar o leitor ao layout real do app.

## Como compilar pelo GitHub

1. Crie um repositório privado, por exemplo `Lead-Scanner`.
2. Envie todo o conteúdo desta pasta para a **raiz** do repositório, incluindo a pasta `.github`.
3. Abra a aba **Actions**. A compilação "Build APK" começa sozinha a cada envio.
4. Quando terminar, abra a execução e baixe **LeadScanner-apk** em *Artifacts*. Dentro do .zip está o `app-debug.apk`.

## Como instalar no Moto G06

1. Copie o `app-debug.apk` para o celular e abra o arquivo. Autorize a instalação de fontes desconhecidas.
2. Abra o Lead Scanner e toque em **Ativar leitura de tela**.
3. Se o Android mostrar "Configuração restrita", vá em **Configurações > Apps > Lead Scanner > menu ⋮ > Permitir configurações restritas**. Depois volte e ative.
4. Em **Acessibilidade > Apps instalados > Lead Scanner**, ative o serviço.

## Boas práticas

- Use uma conta secundária no celular de testes.
- Role os comentários em ritmo normal e respeite o limite diário de perfis (40 por padrão).
- Faça a abordagem por ligação ou WhatsApp, e não por DMs em massa.
