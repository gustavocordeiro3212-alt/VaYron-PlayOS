# VaYron PlayOS

Central de jogos Android com interface inspirada em PlayStation 5, Steam Deck e Xbox.

## Dispositivo inicial
- Samsung Galaxy A51 — Android 13
- Redmi Note 12 — controle remoto

## O que já está implementado no código
- Aplicativo Android nativo com interface WebView local.
- Biblioteca que lista aplicativos inicializáveis e permite abri-los.
- Servidor de controle na rede local (porta TCP 8765).
- Pareamento com PIN de seis dígitos e token de sessão.
- Comandos HOME, VOLTAR, RECENTES, notificações, configurações rápidas, toque e deslize.
- Serviço de Acessibilidade para executar gestos, ativado manualmente pelo usuário.
- GitHub Actions para compilar e publicar o APK debug como artefato.

## Como testar quando o APK estiver compilado
1. Instale o mesmo APK no A51 e no Redmi.
2. Conecte os dois à mesma rede Wi-Fi.
3. No A51, abra PlayOS e toque em **Iniciar servidor**.
4. No A51, toque em **Ativar controle** e habilite o serviço VaYron PlayOS nas configurações de Acessibilidade.
5. Anote o IP e o PIN mostrados no A51.
6. No Redmi, informe IP e PIN em **Conectar ao A51** e toque em **Parear Redmi**.
7. Use o touchpad e os botões de navegação.

## Segurança e limites
- O servidor deve ser usado somente em uma rede local confiável. O tráfego HTTP local não é criptografado; não encaminhe a porta 8765 para a internet.
- O PIN e o token limitam o acesso, mas não substituem TLS/VPN em redes não confiáveis.
- O Android pode encerrar o serviço em situações de economia de bateria.
- O controle de toque exige que o serviço de Acessibilidade seja ativado manualmente no A51.
- A biblioteca só inicia aplicativos que o Android disponibiliza por uma Activity de launcher.
- O modo Linux/desktop completo ainda não está implementado. O projeto mantém o Android original e não promete desempenho de PC.

## Compilação
O workflow **Android APK** compila a variante debug e disponibiliza o arquivo em Actions → execução mais recente → Artifacts.
