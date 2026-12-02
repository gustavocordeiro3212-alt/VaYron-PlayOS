# VaYron PlayOS

Central de jogos Android com interface inspirada em PlayStation 5, Steam Deck e Xbox.

## Dispositivos
- Samsung Galaxy A51 — Android 13 (host)
- Redmi Note 12 — controle e visualização remota

## Recursos implementados no código
- App Android nativo com interface local.
- Biblioteca de apps Android inicializáveis.
- Servidor LAN na porta TCP 8765.
- Pareamento com PIN de seis dígitos e token de sessão.
- Navegação HOME, VOLTAR, RECENTES, notificações e configurações rápidas.
- Toque e deslize remotos via serviço de Acessibilidade.
- Captura de tela com MediaProjection, sempre mediante confirmação do Android no A51.
- Transmissão de frames JPEG autenticados para o Redmi pela rede local.
- Workflow GitHub Actions para gerar APK debug.

## Configurar o controle remoto
1. Instale o mesmo APK nos dois aparelhos e conecte-os à mesma rede Wi-Fi.
2. No A51, toque em **Iniciar servidor**.
3. No A51, toque em **Ativar controle** e habilite VaYron PlayOS nas configurações de Acessibilidade.
4. Anote o IP e o PIN exibidos no A51.
5. No Redmi, informe o IP e PIN e toque em **Parear Redmi**.

## Espelhamento de tela
1. No A51, toque em **Compartilhar tela do A51**.
2. Confirme o diálogo oficial de captura de tela do Android.
3. No Redmi, toque em **Ver tela no Redmi**.
4. Para encerrar, pare a visualização no Redmi e toque em **Parar captura** no A51.

A captura não é escondida: o Android pede autorização e mantém uma notificação enquanto a tela está sendo compartilhada. A transmissão usa JPEG em resolução reduzida e é voltada à rede Wi-Fi local; não é streaming de baixa latência para jogos competitivos.

## Segurança e limitações
- O servidor usa HTTP na LAN e não criptografa o tráfego. Use apenas em uma rede Wi-Fi confiável e nunca encaminhe a porta 8765 para a internet.
- O PIN e o token de sessão controlam o acesso, mas não substituem TLS/VPN em redes não confiáveis.
- O controle por toque exige ativar manualmente o serviço de Acessibilidade.
- O Android pode limitar serviços em segundo plano por economia de bateria.
- O modo Linux/desktop Debian completo ainda está em desenvolvimento; esta versão não executa aplicativos Linux nem oferece aceleração gráfica de PC.

## Compilação
O workflow **Android APK** compila a variante debug e disponibiliza o ZIP em Actions → execução mais recente → Artifacts.
