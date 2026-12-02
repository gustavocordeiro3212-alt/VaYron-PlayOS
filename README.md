# VaYron PlayOS

Central de jogos Android com interface inspirada em PlayStation 5, Steam Deck e Xbox.

## Dispositivos-alvo
- Samsung Galaxy A51 — Android 13 (host Linux e biblioteca).
- Redmi Note 12 — controle e acesso remoto pela rede Wi-Fi local.

## Recursos do PlayOS
- Aplicativo Android nativo com interface WebView premium.
- Biblioteca de aplicativos Android inicializáveis.
- Servidor LAN na porta TCP 8765.
- Pareamento com PIN de seis dígitos e token de sessão.
- Navegação HOME, VOLTAR, RECENTES, notificações e configurações rápidas.
- Toque e deslize remotos via serviço de Acessibilidade.
- Captura de tela com MediaProjection, sempre mediante confirmação do Android no A51.
- Transmissão de frames JPEG autenticados para o Redmi pela rede local.

## Linux Debian ARM64
- Runtime PRoot ARM64 compilado de fontes fixadas e empacotado em `jniLibs`.
- O app localiza a imagem Debian Trixie ARM64, baixa `rootfs.tar.xz`, valida SHA-256 publicado pelo servidor e extrai o rootfs no armazenamento privado do app.
- O instalador base exige pelo menos 1,2 GB livres. Não precisa de root, Termux ou permissões de armazenamento compartilhado.
- Terminal interativo executa `/bin/bash` dentro do Debian pelo PRoot.
- A instalação opcional do desktop baixa XFCE, terminal XFCE, TigerVNC, noVNC, websockify e dependências leves.
- A área gráfica é servida por VNC na porta 5901 e noVNC/WebSocket na porta 6080. A senha VNC é aleatória, com oito caracteres, e é mostrada ao iniciar a sessão.
- A resolução inicial do desktop é 1280×720 com profundidade de 16 bits para reduzir o consumo de memória.
- O botão **Abrir no navegador** usa o IP local do A51 (ou o IP pareado no Redmi) e abre a interface noVNC no navegador do aparelho.

## Configurar o controle remoto
### Na mesma rede Wi-Fi
1. Instale o APK nos dois aparelhos e conecte-os à mesma rede.
2. No A51, toque em **Iniciar servidor** e, se quiser controlar toques, habilite VaYron PlayOS em **Acessibilidade**.
3. Anote o IP e o PIN exibidos no A51.
4. No Redmi, informe IP e PIN e toque em **Parear Redmi**.

### De qualquer lugar (VPN privada)
1. Instale **Tailscale** nos dois aparelhos e entre na mesma conta/ rede privada.
2. No A51, inicie o servidor do PlayOS e habilite Acessibilidade se for controlar a tela.
3. No app Tailscale do A51, copie o IP Tailscale (normalmente `100.x.x.x`).
4. No Redmi, conectado ao Tailscale, informe esse IP e o PIN do A51 no PlayOS e toque em **Conectar aparelho**.
5. Mantenha o A51 ligado, conectado à internet e com o servidor ativo. A primeira conexão pode pedir confirmação de captura de tela no A51.

O PlayOS não faz varredura pública de aparelhos: a descoberta automática não atravessa redes e exporia dispositivos. O Tailscale cria uma rede privada entre os dois. O servidor do PlayOS continua usando HTTP; use-o somente dentro dessa VPN privada, nunca exponha a porta 8765 diretamente à internet.

## Instalar o Linux
1. No A51, abra o modo PC e instale o Debian ARM64.
2. Depois da instalação, abra o terminal para comandos Linux.
3. Opcionalmente, toque em **Instalar XFCE · VNC**. Essa etapa precisa de pelo menos 2 GB livres além do Debian e pode baixar centenas de MB ou mais.
4. Toque em **Iniciar desktop**, guarde a senha VNC gerada e abra no navegador do Redmi.

## Espelhamento de tela Android
1. No A51, toque em **Compartilhar tela do A51**.
2. Confirme o diálogo oficial de captura de tela do Android.
3. No Redmi, toque em **Ver tela no Redmi**.
4. Para encerrar, pare a visualização no Redmi e toque em **Parar captura** no A51.

## Segurança e limitações
- O servidor de controle usa HTTP na LAN e não criptografa o tráfego. Use apenas em uma rede Wi-Fi confiável e nunca encaminhe as portas 8765, 5901 ou 6080 para a internet.
- A senha VNC protege a sessão gráfica, mas a conexão VNC/noVNC não usa TLS. Para redes não confiáveis, use uma VPN privada como Tailscale ou WireGuard.
- O PIN e o token de sessão controlam o acesso remoto Android, mas não substituem TLS/VPN.
- O controle por toque exige ativar manualmente o serviço de Acessibilidade.
- O Android pode limitar serviços em segundo plano por economia de bateria.
- PRoot não é uma máquina virtual completa: não oferece kernel Linux próprio, aceleração gráfica de PC ou compatibilidade irrestrita com jogos de desktop.
- XFCE/VNC é uma área de trabalho remota leve, não transforma o A51 em um PC/Steam Deck de desempenho equivalente.
- O desktop foi integrado ao código, mas ainda precisa de validação prática no A51; o projeto não declara funcionamento testado em hardware.

## Compilação
O workflow **Android APK** compila a variante debug e disponibiliza o artefato em GitHub Actions → execução mais recente → Artifacts. A CI repete a compilação em caso de falhas temporárias de download de dependências Maven.
