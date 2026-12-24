# DeviceSwitcher

Aplicativo Android, em Kotlin, que descobre dispositivos próximos pela rede local e por
Bluetooth, identifica **modelo e sistema operacional** de cada um, e oferece controle
remoto — incluindo desligamento — para os aparelhos em que isso é tecnicamente possível.

---

## 1. Leia isto antes de tudo: o que é e o que não é possível

A ideia de "controle universal que desliga qualquer aparelho próximo" esbarra numa
limitação que não é do Android nem deste app:

> **Não existe protocolo universal de desligamento remoto.**
> Windows, macOS, Linux, iOS e Android não aceitam, por padrão, um comando de
> desligamento vindo da rede. Isso é proposital: um sistema que aceitasse seria
> indefensável — qualquer pessoa na mesma rede Wi-Fi derrubaria as máquinas das outras.

Então o app faz o que é real. A tabela abaixo é o escopo honesto do projeto:

| Tipo de aparelho | Descoberta | Identificação de SO/modelo | Desligar | Como |
|---|---|---|---|---|
| PC Windows / macOS / Linux | ✅ | ✅ exata, com o agente | ✅ | Agente companheiro instalado pelo dono |
| PC sem o agente | ✅ | ⚠️ inferida | ❌ | Nenhum serviço de desligamento existe por padrão |
| Smart TV LG (webOS) | ✅ | ✅ | ✅ standby | WebSocket SSAP, após autorizar na tela da TV |
| Smart TV Samsung (Tizen) | ✅ | ✅ | ✅ standby | WebSocket da API de controle remoto |
| Roku / streaming stick | ✅ | ✅ | ✅ standby | Roku ECP (HTTP, sem autenticação) |
| Chromecast / Google TV | ✅ | ✅ | ❌ | O Cast não expõe desligamento |
| Android / Android TV (inclui 16+) | ✅ | ✅ via BLE Fast Pair / ADB mDNS / MAC aleatorio | ❌ | Exigiria ADB pareado ou app do fabricante |
| iPhone / iPad | ✅ | ✅ via BLE Continuity / mDNS / MAC aleatorio | ❌ | A Apple não expõe controle, e não há contorno |
| Impressoras, roteadores, IoT | ✅ | ⚠️ parcial | ❌ | Identificados, não controlados |
| Qualquer PC com o agente | ✅ | ✅ | ✅ **desligamento real** | Modo aberto (padrao, sem parear) ou HMAC-SHA256 (`--require-pairing`) |

Além de desligar, o app oferece **Wake-on-LAN** (ligar) para máquinas cujo endereço MAC
seja conhecido, e volume / mudo / play-pause nas TVs.

O app **nunca mostra um botão que não funciona**: cada ação só aparece depois que um
caminho de controle concreto foi confirmado (porta aberta, agente pareado, handshake
concluído). Essa é a regra que organiza toda a camada de controle.

---

## 2. Arquitetura

### 2.1 Grafo de módulos

```
                              ┌─────────┐
                              │  :app   │  composition root, navegação, permissões
                              └────┬────┘
            ┌──────────────────────┼──────────────────────┐
            ▼                      ▼                      ▼
   ┌────────────────┐   ┌────────────────────┐   ┌─────────────────┐
   │ :feature:radar │   │:feature:devicedetail│   │:feature:settings│
   └───────┬────────┘   └──────────┬─────────┘   └────────┬────────┘
           └───────────────────────┼──────────────────────┘
                                   ▼
                           ┌───────────────┐
                           │  :core:data   │  orquestração + persistência
                           └───┬───────┬───┘
                   ┌───────────┘       └───────────┐
                   ▼                               ▼
          ┌─────────────────┐             ┌────────────────┐
          │ :discovery:api  │             │  :control:api  │   contratos
          └────────┬────────┘             └───────┬────────┘
          ┌────────┴────────┐                     │
          ▼                 ▼                     ▼
┌──────────────────┐ ┌────────────────────┐ ┌─────────────────────┐
│:discovery:network│ │:discovery:bluetooth│ │ :control:protocols  │
│ mDNS, SSDP,      │ │ BLE + clássico     │ │ agente, WoL, Roku,  │
│ varredura, agente│ │                    │ │ webOS, Samsung      │
└──────────────────┘ └────────────────────┘ └─────────────────────┘
                                   │
                                   ▼
                        ┌─────────────────────┐
                        │    :core:model      │  Kotlin puro, sem Android
                        │  domínio + fusão    │
                        │  + impressão digital│
                        └─────────────────────┘
                                   ▲
                        ┌──────────┴──────────┐
                        │   :agent-desktop    │  JVM, roda no PC alvo
                        └─────────────────────┘
```

Módulos de apoio: `:core:common` (dispatchers, rede, permissões, log) e
`:core:designsystem` (tema e componentes Compose).

### 2.2 As regras que o grafo impõe

- **`:core:model` não conhece Android.** É Kotlin/JVM puro: domínio, fusão de
  evidências e o motor de impressão digital. Por isso toda a lógica difícil é testável
  em JVM, sem emulador — e por isso o `:agent-desktop` consegue compartilhar o
  protocolo com o app em vez de duplicá-lo.
- **Contratos separados das implementações.** `:discovery:api` define o que é um
  scanner; `:discovery:network` e `:discovery:bluetooth` implementam. `:control:api`
  define o que é um controlador; `:control:protocols` implementa. Adicionar suporte a
  uma marca nova de TV é escrever uma classe e registrá-la — nada mais no app muda.
- **Features não se enxergam.** `:feature:radar` e `:feature:devicedetail` conversam
  apenas através de `:core:data` e da navegação, definida em `:app`.
- **Dependência aponta sempre para dentro.** Nenhum módulo de baixo nível importa um de
  cima. É o que torna possível trocar a implementação do repositório por uma falsa em
  um único ponto.

### 2.3 Injeção de dependência

Injeção **manual**, em `app/di/AppContainer.kt`.

O grafo deste app tem um escopo só, e tudo vive enquanto o processo vive. Hilt traria
processamento de anotações e tempo de build maior para resolver o que cinco `by lazy`
resolvem. O que importa para a arquitetura está preservado: nenhuma tela constrói as
próprias dependências, ViewModels recebem **interfaces** pelo construtor, e trocar a
implementação real pela falsa é mudar uma linha.

---

## 3. Como o app descobre os dispositivos

Seis técnicas rodam **em paralelo**, cada uma cega em relação às outras. Nenhuma
sozinha dá conta.

| Scanner | Acha | Entrega de identificação |
|---|---|---|
| `AgentBeaconScanner` | PCs com o agente | SO, versão, modelo e MAC **exatos** |
| `MdnsScanner` | Quem se anuncia (Cast, AirPlay, impressoras, Macs) | Modelo via registros TXT |
| `SsdpScanner` | Smart TVs, consoles, roteadores, PCs com UPnP | Cabeçalho `SERVER:` com SO e versão |
| `SubnetSweepScanner` | **Todo** host com pilha IP ativa | Portas TCP abertas, hostname, latência |
| `BleScanner` | Celulares, wearables, fones, IoT | Company ID + **distância em metros** |
| `BluetoothClassicScanner` | Caixas de som, fones, carros, PCs antigos | Class of Device |

A varredura de sub-rede roda em duas fases. A primeira checa *vida* em cada endereço —
ICMP mais oito portas indicativas. Só quem respondeu passa pela segunda, que sonda a
lista completa de portas.

Fase única seria inviável: numa /24, sondar 24 portas em 253 endereços dá ~6 000
conexões de 300 ms. Como cada `connect` bloqueia uma thread inteira esperando o timeout
e `Dispatchers.IO` tem 64 threads, isso levaria ~30 s — mais que o dobro da janela de
varredura, que seria cortada no meio. Pelo mesmo motivo os sockets usam
`limitedParallelism(256)` em vez do pool padrão: são threads praticamente ociosas
esperando rede, e não faz sentido limitá-las ao número de núcleos.

Quando a varredura encontra a porta do agente aberta, o app consulta o endpoint
`/v1/status` por HTTP e recebe o retrato exato da maquina: SO, versao, modelo, MAC e
**todos os enderecos do ipconfig** (IPv4, gateway, DNS). Isso vale mesmo quando o beacon
UDP nao chegou - por exemplo, atraves da NAT do emulador, que encaminha TCP mas descarta
broadcast. E a razao de o MAC aparecer (e o Wake-on-LAN ficar disponivel) mesmo sem o
app poder le-lo pela rede.

### Deteccao de celulares modernos (iOS e Android 16+)

iPhones e Androids recentes foram endurecidos justamente para **nao** serem
identificados na rede: randomizam o MAC por rede, fecham as portas e quase nao se
anunciam por Wi-Fi. Um aparelho desses, parado, e quase invisivel - e isso e de
proposito. O que o app faz e pegar os sinais que esses aparelhos ainda emitem o tempo
todo, mesmo "parados":

- **BLE Continuity da Apple** - iPhones/iPads transmitem pacotes de AirDrop, Handoff e
  "Nearby" constantemente, todos com o company ID 0x004C. O primeiro byte de cada pacote
  diz o tipo; "Nearby Info" e "Handoff" confirmam **iPhone/iPad ativo rodando iOS**, e
  "Proximity Pairing" / "Magic Switch" separam AirPods e Apple Watch.
- **Google Fast Pair / Nearby** - os UUIDs de servico BLE equivalentes no Android,
  denunciam **Android recente**.
- **MAC aleatorio** - o bit "localmente administrado" ligado e, por si so, assinatura
  de celular/tablet moderno (iOS 14+ / Android 10+). O app usa isso como pista de
  categoria e deixa de tentar OUI (que num MAC aleatorio so daria lixo).
- **Servicos mDNS moveis** - `_rdlink`, `_apple-mobdev2`, `_airdrop` (iOS) e
  `_adb-tls-pairing` (Android com depuracao sem fio).

**Teto honesto:** um iPhone/Android 16 totalmente idle, com Bluetooth desligado, nao
tem como ser identificado - nenhum app consegue, por design da Apple e do Google. Os
sinais acima pegam o caso comum (Bluetooth ligado, que e o normal), e a tela de detalhe
sempre explica em que evidencia a conclusao se apoiou.

### 3.1 Fusão de evidências

O mesmo notebook aparece em cinco técnicas ao mesmo tempo. Sem fusão, a lista mostraria
cinco "dispositivos".

`DeviceAggregator` resolve isso como um problema de **componentes conexos**, com
union-find. Duas evidências são do mesmo aparelho se compartilham MAC, endereço
Bluetooth, IP ou hostname. Union-find é necessário porque a relação é transitiva: a
evidência A tem MAC+IP, a B só o IP, a C só o MAC — as três são o mesmo aparelho mesmo
que B e C não compartilhem nada entre si.

### 3.2 Identificação de SO e modelo

`OsFingerprinter` é um **classificador por votação**, não uma árvore de `if/else`. Cada
pista soma pontos para uma família de SO e uma categoria de aparelho; o maior total
vence.

A árvore foi descartada porque as pistas se contradizem na vida real: uma Smart TV
Samsung moderna responde AirPlay (pista de Apple), expõe a porta 8001 (Tizen) e tem OUI
da Samsung. Uma árvore daria a resposta da primeira condição que casasse; a votação
deixa o peso decidir. Esse caso específico é um dos testes.

Exemplos de pistas e pesos:

| Evidência | Conclusão | Peso |
|---|---|---|
| Porta 62078 aberta | iOS (lockdownd) | 45 |
| `SERVER: ... Roku/12.5.0` | Roku OS 12.5.0 | 50 |
| TXT `md=Chromecast Ultra` | Chromecast, modelo exato | 40 |
| Portas 135/139/445 | Windows | 30 |
| TTL 128 | Windows | 12 |
| OUI `A4:83:E7` | Apple | 8 |
| Agente respondeu | **o que ele disse**, confiança 1.0 | — |

Cada conclusão vem acompanhada das **justificativas em texto**, exibidas na tela de
detalhe. Um app que anuncia "Windows 11" sem dizer de onde tirou isso está pedindo
confiança cega; mostrar as evidências torna o método verificável.

### 3.3 Distância e "raio apropriado"

Só Bluetooth e BLE dão distância, via RSSI e o modelo log-distance path loss:

```
d = 10 ^ ((txPower − RSSI) / (10 · n))
```

`n` é configurável na tela de ajustes (2,0 = espaço livre; 2,7 = casa ou sala de aula;
4,0 = muitas paredes).

**O app não finge precisão que não tem.** O erro do RSSI fica entre 20% e 100% —
parede, corpo humano e orientação da antena mudam o valor sem o aparelho sair do lugar.
Por isso a interface destaca a **faixa** (Ao alcance da mão / Perto / Longe) e trata o
número em metros como informação secundária.

Dispositivos achados só por IP não têm distância medível e são marcados como **"Mesma
rede"** — o app diz que não sabe, em vez de inventar um número.

---

## 4. Como o app controla os dispositivos

### 4.1 O agente companheiro — o caminho real para desktops

`:agent-desktop` é um JAR de ~2,8 MB que o **dono da máquina** instala. Ele é a
autorização explícita que o sistema operacional não dá sozinho.

### Modo aberto x modo seguro

Por padrao o agente roda em **modo aberto**: aceita comandos de qualquer aparelho na
rede local, sem pareamento. E o fluxo mais simples para demonstrar - o app desliga a
maquina direto, sem codigo. A unica barreira e a restricao a IPs privados: o agente
recusa conexoes que nao venham da rede local, mesmo que a porta seja exposta por engano.

Rodar com `--require-pairing` liga o **modo seguro**, com as cinco camadas abaixo. A
escolha e do dono da maquina: o agente anuncia o modo no beacon, e o app se adapta -
mostra "Parear" so quando o agente exige.

**Modo seguro - cinco camadas:**

1. **Código de pareamento** impresso no terminal da própria máquina. Quem não está ali
   fisicamente não consegue ler. Vale 15 minutos e troca a cada uso.
2. **Segredo de 256 bits** por celular, entregue no pareamento. Revogar um aparelho não
   afeta os outros.
3. **HMAC-SHA256** sobre `método|caminho|timestamp|nonce|corpo`. Sem o segredo não há
   como forjar nem alterar um comando.
4. **Janela de 90 segundos** no timestamp.
5. **Nonce de uso único** — um comando capturado não pode ser reenviado nem dentro da
   janela.

Mais uma defesa: o agente recusa conexões que não venham de IP privado, mesmo que o
roteador exponha a porta por engano.

```
./gradlew :agent-desktop:fatJar
java -jar agent-desktop/build/libs/device-switcher-agent.jar
```

| Argumento | Efeito |
|---|---|
| `--port=48915` | porta HTTP de comandos |
| `--discovery=48916` | porta UDP de descoberta |
| `--dry-run` | registra os comandos em vez de executá-los |
| `--reset` | apaga todos os pareamentos |

> `--dry-run` existe para a apresentação do trabalho: mostra o fluxo completo sem
> desligar o notebook no meio da demonstração.

O agente executa o comando nativo de cada sistema — `shutdown /s` no Windows,
`systemctl poweroff` no Linux, AppleScript no macOS. Desligar é das operações menos
padronizadas que existem, e `PowerCommandExecutor` é onde essa bagunça fica contida.

### 4.2 Controladores de TV

| Controlador | Protocolo | Pareamento |
|---|---|---|
| `RokuEcpController` | `POST /keypress/PowerOff` | nenhum — a Roku assume que estar na LAN basta |
| `WebOsController` | WebSocket SSAP, porta 3000 | a TV mostra um aviso; o dono aceita no controle |
| `SamsungTizenController` | WebSocket, porta 8001 | a TV pede autorização e devolve um token |
| `WakeOnLanController` | pacote mágico UDP | nenhum — só precisa do MAC |

**Uma decisão de segurança que vale explicar na defesa do trabalho:** TVs Samsung de
2020 em diante só aceitam a porta 8002, com TLS e certificado autoassinado. Seria
trivial desligar a validação de certificados para fazer funcionar. O app **não faz
isso** — aceitar qualquer certificado abriria todo o tráfego a interceptação, e não vale
trocar isso pela conveniência de desligar uma TV. Nesse caso o controlador reporta a
limitação em vez de burlar o TLS.

### 4.3 Escolha de caminho

`ControllerRegistry` decide qual controlador usar quando há mais de um caminho:
endpoints **já pareados** primeiro, depois por ordem de confiabilidade. Se o preferido
falhar, tenta o próximo; se todos falharem, devolve o último erro — nunca um sucesso
silencioso.

---

## 5. Limitações conhecidas (e por que elas existem)

Documentadas aqui porque são decisões de plataforma, não descuidos:

| Limitação | Causa | O que o app faz |
|---|---|---|
| **Android 16+ bloqueia a rede local** | A permissão de runtime `ACCESS_LOCAL_NETWORK` passou a ser exigida; sem ela **toda** conexão a endereço local falha com `EPERM` | Declarada no manifesto e pedida junto das demais permissões de varredura |
| **MAC dos vizinhos indisponível** | Android 10+ bloqueou `/proc/net/arp` por privacidade; não há API substituta | O usuário pode digitar o MAC; o agente informa o próprio |
| **Endereço BLE muda sozinho** | iPhones e Androids rotacionam o endereço para não serem rastreados | O mesmo aparelho pode reaparecer com outra identidade entre varreduras |
| **Tráfego em texto claro liberado globalmente** | A configuração de segurança de rede do Android aceita domínios e IPs literais, mas **não** faixas CIDR | O app só monta URL a partir de endereço da própria sub-rede |
| **iOS não é controlável** | A Apple não expõe nada equivalente | O app identifica, mostra, e não oferece ação |
| **Wake-on-LAN não confirma nada** | O protocolo é de mão única, sem resposta | O resultado diz "pacote enviado", nunca "ligou" |
| **Pareamentos em DataStore sem criptografia** | O sandbox do Android já isola o arquivo de outros apps | Suficiente para o escopo; `EncryptedFile` seria o passo seguinte em produção |

---

## 6. Testes

**62 testes**, todos em JVM pura — nenhum exige emulador ou aparelho:

| Módulo | Testes | Cobre |
|---|---|---|
| `:core:model` | 11 | Impressão digital: Windows, iPhone, Apple TV, Chromecast, Roku, roteador, o caso Samsung+AirPlay, ausência de evidência |
| `:core:model` | 11 | Fusão transitiva, normalização de MAC, RSSI mais forte, id estável entre varreduras |
| `:core:model` | 9 | Estimativa de distância, faixas, ausência de RSSI |
| `:core:model` | 7 | HMAC: adulteração de corpo, reuso de timestamp, ordem dos campos |
| `:control:api` | 6 | Escolha de endpoint, fallback, pareamento pendente |
| `:core:data` | 8 | Orquestração, scanner que falha, bloqueio, MAC manual, emissão incremental |
| `:agent-desktop` | 10 | **Integração HTTP real**: código errado, código reusado, assinatura adulterada, nonce repetido, timestamp vencido |

```
./gradlew test
```

Os testes do agente sobem o servidor de verdade e conversam com ele por HTTP. É a parte
mais perigosa do projeto — um erro de autenticação ali seria um serviço que desliga a
máquina para qualquer um que peça — e cada caminho de recusa tem um teste próprio.

---

## 7. Como rodar

**Requisitos:** JDK 17+, Android SDK com API 37 (o Gradle baixa o que faltar).

```bash
./run          # emulador + agente + app, tudo de uma vez
./gradlew test # os 64 testes
```

Detalhes, variações e solução de problemas: **[COMO-RODAR.md](COMO-RODAR.md)**.

### Rodando no emulador

O emulador **não tem rádio Bluetooth** e o broadcast UDP não atravessa a NAT, então os
scanners de Bluetooth e o `AgentBeaconScanner` ficam sem resultado. Ainda assim dá para
demonstrar o fluxo inteiro do agente sem celular físico: a varredura de sub-rede
encontra o **PC hospedeiro em `10.0.2.2`** (a NAT encaminha TCP para o host) e o identifica
como Windows pelas portas SMB/RPC, e o mDNS atravessa até a rede real.

```bash
# criar o dispositivo virtual (uma vez)
avdmanager create avd --name DeviceSwitcher_API37   --package "system-images;android-37.0;google_apis_playstore;x86_64" --device pixel_7

emulator -avd DeviceSwitcher_API37
./gradlew :app:installDebug
```

### Roteiro de demonstração

1. Rode o agente no notebook com `--dry-run` e deixe o terminal visível.
2. No celular, na mesma rede Wi-Fi, abra o app e toque em **Procurar**.
3. Os primeiros dispositivos aparecem em menos de um segundo; a varredura completa leva
   cerca de doze.
4. Toque no notebook na lista — ele aparece com SO, versão e modelo exatos, e a
   justificativa dirá que a informação veio do agente.
5. Toque em **Parear**, digite o código do terminal.
6. Toque em **Desligar**, escolha o aviso prévio e confirme. O terminal registra o
   comando sem executá-lo.
7. Toque numa Smart TV para ver a identificação inferida e a lista de evidências que
   levaram a ela.

**O app não varre sozinho ao abrir.** Mexer no rádio e varrer a rede são operações
visíveis para quem está em volta; disparar isso sem o usuário pedir seria agir por
conta própria.

---

## 8. Stack

Kotlin 2.5 · AGP 9.5 · Gradle 9.6 · Jetpack Compose (Material 3) · Coroutines + Flow ·
Navigation Compose · DataStore · OkHttp · kotlinx.serialization · JUnit + Turbine

`minSdk 26` · `targetSdk 37` · `compileSdk 37.1`

---

## 9. Uso responsável

Este app foi feito para controlar **os seus próprios aparelhos**, na sua própria rede.

A varredura de rede e o desligamento remoto são operações que afetam equipamentos de
outras pessoas quando usadas numa rede compartilhada. Desligar a máquina de alguém sem
autorização pode causar perda de trabalho não salvo — e, dependendo do contexto,
caracterizar infração disciplinar ou crime.

O desenho do app segue essa preocupação: a varredura é limitada à própria sub-rede, o
desligamento de desktops exige um agente que o dono da máquina instalou e pareou
pessoalmente, e toda ação destrutiva passa por uma confirmação explícita com aviso
prévio configurável.
