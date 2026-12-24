# Como rodar o DeviceSwitcher

Guia prático para esta máquina. O ambiente já está configurado: SDK, emulador
`DeviceSwitcher_API37` e as tarefas do VS Code.

---

## Caminho rápido (VS Code)

`Ctrl+Shift+P` → **Run Task** → escolha:

| Tarefa | O que faz |
|---|---|
| **Demo completa** | sobe o emulador, instala o app e inicia o agente em simulação |
| Emulador: iniciar | só o emulador |
| App: instalar e abrir | compila, instala e abre o app |
| Agente: rodar (simulacao) | agente sem desligar de verdade |
| Agente: compilar | regera o JAR (só após mexer no agente) |
| Logcat do app | acompanha os logs da varredura |
| Testes | roda os 64 testes |
| Build completo | compila tudo |

---

## Caminho pelo terminal

```bash
cd /c/Users/gabri/Downloads/deviceSwitcher

# 1. emulador (deixe esta janela aberta)
~/AppData/Local/Android/Sdk/emulator/emulator.exe \
  -avd DeviceSwitcher_API37 -gpu angle_indirect -no-boot-anim

# 2. app
./gradlew :app:installDebug

# 3. agente, em outra janela (deixe aberta)
java -jar agent-desktop/build/libs/device-switcher-agent.jar --dry-run
```

> **O `-gpu angle_indirect` é obrigatório aqui.** Sem ele o emulador cai com
> `Failed to find ColorBuffer` — limitação do driver da Radeon integrada.

---

## No app, passo a passo

1. **Conceder permissões** — na primeira vez aparece um cartão listando o que falta.
   Toque no botão e aceite as quatro: rede local, Wi-Fi próximo e as duas de Bluetooth.
   Sem a `ACCESS_LOCAL_NETWORK` o Android 16+ bloqueia toda conexão local e a varredura
   não acha nada.
2. **Procurar** — a varredura leva ~12 s. Os primeiros aparelhos surgem em menos de um
   segundo.
3. **Tocar no computador** da lista — ele aparece como *Computador · Windows*. No
   emulador o PC hospedeiro é o `10.0.2.2`.
4. **Parear** — digite o código de 6 dígitos que o agente mostra no terminal. Ele vale
   15 minutos e muda a cada uso; se der "código vencido", pegue o novo no terminal.
5. **Desligar** — escolha o aviso prévio e confirme. Com `--dry-run`, o terminal mostra
   o comando que seria executado, sem executá-lo.

Para desligar **de verdade**, rode o agente sem `--dry-run`.

---

## O que não funciona no emulador

- **Bluetooth** — o emulador não tem rádio. Os dois scanners reportam
  "hardware indisponível", e não há distância em metros.
- **Beacon UDP do agente** — o broadcast não atravessa a NAT, então o SO vem inferido
  por portas em vez de exato, e o MAC fica indisponível.

O resto funciona: a varredura acha o PC hospedeiro, o mDNS alcança a rede real, e todo
o fluxo de pareamento e controle roda normalmente.

---

## Com um celular de verdade

1. **Configurações → Sobre o telefone** → toque 7× em *Número da versão*
2. **Opções do desenvolvedor** → ative *Depuração USB*
3. Conecte o cabo e aceite "Permitir depuração USB?"
4. `./gradlew :app:installDebug`

O celular e o PC precisam estar na **mesma rede Wi-Fi**. Aí sim o Bluetooth funciona e
o agente é encontrado pelo beacon, com SO, versão, modelo e MAC exatos.

---

## Problemas comuns

| Sintoma | Causa | Solução |
|---|---|---|
| `adb devices` mostra `unauthorized` | chave do adb não aceita | `adb kill-server && adb start-server` |
| Emulador cai ao abrir | driver gráfico | use `-gpu angle_indirect` |
| Varredura não acha nada | falta `ACCESS_LOCAL_NETWORK` | conceda pelo cartão no app |
| "Código incorreto ou vencido" | código passou de 15 min ou já foi usado | pegue o novo no terminal do agente |
| JAR do agente sumiu | `./gradlew clean` apaga `build/` | `./gradlew :agent-desktop:fatJar` |
