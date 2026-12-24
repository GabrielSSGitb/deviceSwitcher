# Como rodar o DeviceSwitcher

## Um comando

```bash
./run
```

Sobe o emulador (centralizado na tela), o agente numa janela separada com o código de
pareamento, compila, instala e abre o app. No cmd ou PowerShell, use `run`.

| Variação | Efeito |
|---|---|
| `./run` | emulador + agente em simulação + app |
| `./run --real` | o agente **desliga de verdade** |
| `./run --sem-emulador` | usa o celular conectado por USB |
| `./run --com-permissoes` | concede as permissões por adb, pulando os diálogos |

Rodar de novo com o ambiente já no ar é seguro: o script reaproveita o emulador e o
agente que estiverem rodando, e só reinstala o app.

---

## Depois, no app

1. **Conceder permissões** — na primeira vez aparece um cartão listando o que falta.
   Aceite as quatro: rede local, Wi-Fi próximo e as duas de Bluetooth. Sem a
   `ACCESS_LOCAL_NETWORK` o Android 16+ bloqueia toda conexão local e a varredura não
   acha nada.
2. **Procurar** — leva ~12 s. Os primeiros aparelhos surgem em menos de um segundo.
3. **Tocar no computador** da lista. No emulador o PC hospedeiro é o `10.0.2.2`.
4. **Desligar** — escolha o aviso prévio e confirme, direto. O agente roda em **modo
   aberto** por padrão e não pede pareamento. Em simulação, a janela do agente mostra
   o comando que seria executado.

   > Para exigir pareamento (código de 6 dígitos + assinatura), rode o agente com
   > `--require-pairing`. Aí a tela de detalhe mostra o botão **Parear** antes das ações.

---

## Pelo VS Code

`Ctrl+Shift+P` → **Run Task**:

| Tarefa | O que faz |
|---|---|
| **Rodar tudo** | o mesmo que `./run` |
| Emulador: iniciar | só o emulador |
| App: instalar e abrir | compila, instala e abre |
| Agente: rodar (simulacao) | só o agente |
| Logcat do app | acompanha os logs da varredura |
| Testes | roda os 64 testes |
| Build completo | compila tudo |

---

## Passo a passo manual

Se quiser entender o que o `./run` faz, ou rodar cada parte isolada:

```bash
# 1. emulador
~/AppData/Local/Android/Sdk/emulator/emulator.exe \
  -avd DeviceSwitcher_API37 -gpu swangle -no-boot-anim

# 2. app
./gradlew :app:installDebug

# 3. agente, em outra janela
java -jar agent-desktop/build/libs/device-switcher-agent.jar --dry-run
```

> **`-gpu swangle` é obrigatório nesta máquina.** No modo padrão (`auto`) o emulador cai
> com `Failed to find ColorBuffer` — incompatibilidade do gfxstream com o driver da
> Radeon integrada. Os modos válidos são `auto`, `host`, `software`, `lavapipe`,
> `swiftshader` e `swangle`; `angle_indirect` **não existe** mais nesta versão e é
> silenciosamente ignorado.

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
4. `./run --sem-emulador`

O celular e o PC precisam estar na **mesma rede Wi-Fi**. Aí o Bluetooth funciona, há
distância em metros, e o agente é encontrado pelo beacon com SO, versão, modelo e MAC
exatos.

---

## Problemas comuns

| Sintoma | Causa | Solução |
|---|---|---|
| `adb devices` mostra `unauthorized` | chave do adb não aceita | `adb kill-server && adb start-server` |
| Emulador cai ao abrir | driver gráfico | use `-gpu swangle` (o `./run` já usa) |
| Varredura não acha nada | falta `ACCESS_LOCAL_NETWORK` | conceda pelo cartão no app |
| "Código incorreto ou vencido" | passou de 15 min ou já foi usado | pegue o novo na janela do agente |
| JAR do agente sumiu | `./gradlew clean` apaga `build/` | o `./run` recompila sozinho |
