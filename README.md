# Gamepad Bridge

Celular (Android) lê o controle 8BitDo e envia por Wi-Fi (UDP, porta 26760) para o PC,
que cria um controle Xbox 360 virtual.

## Como usar
1. PC: instale o driver ViGEmBus (https://github.com/nefarius/ViGEmBus/releases) e abra `GamepadBridge.exe`.
   Permita o Firewall em "Rede privada" quando o Windows perguntar.
2. Celular: instale o APK, abra o app, conecte o controle (Bluetooth ou dongle 2.4 via OTG).
3. Celular e PC na mesma rede Wi-Fi. O app descobre o PC sozinho (broadcast).
   Se não achar, digite o IP do PC (aparece na janela do PC) no campo do app.

## Gerar os arquivos
- Windows .exe: rode `pc/build_exe.bat`.
- APK: abra a pasta `android/` no Android Studio e use Build > Build APK,
  ou suba o projeto no GitHub: a aba Actions gera APK e EXE (workflow em .github/workflows).

## Dicas
- Coloque o 8BitDo em modo Android/Xbox (ver manual do seu modelo).
- Mantenha o app aberto (o Android só entrega o controle ao app em primeiro plano).
