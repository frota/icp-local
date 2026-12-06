# PKI Local

**Português (Brasil)** · [English](README.en.md)

Crie sua cadeia de certificados, emita identidades de teste e assine PDFs em uma aplicação desktop.

**Java 17 · Swing · Maven.** Autoridades certificadoras, certificados e ferramentas em uma só janela. A interface aparece como **ICP Local** e está em português.

[Destaques](#destaques) · [Executar](#executar) · [Primeiro uso](#primeiro-uso) · [Certificados](#certificados) · [Assinar PDFs](#assinar-pdfs) · [Dados e cuidados](#dados-e-cuidados) · [Desenvolvimento](#desenvolvimento)

> [!IMPORTANT]
> Os certificados gerados são locais, destinados a desenvolvimento e testes. Não possuem confiança oficial nem credenciamento ICP-Brasil.

---

<a id="destaques"></a>
## ✨ Destaques

### 🔗 Da raiz ao certificado final

Crie autoridades raiz autoassinadas e intermediárias. Use qualquer uma delas para emitir certificados de websites, CPF, CNPJ e selos eletrônicos.

### 🌐 TLS para seu ambiente de desenvolvimento

Emita certificados para `localhost`, domínios, wildcards e endereços IPv4/IPv6. Exporte certificado, chave e cadeia nos formatos usados pelo seu servidor.

### 🪪 Identidades brasileiras para testes

Experimente perfis A1/A3 de CPF e CNPJ e selos SE-S/SE-H. A entrada valida CPF e CNPJ, incluindo o formato alfanumérico.

### 🖊️ PDFs assinados na própria janela

Abra um P12/PFX, visualize o PDF e assine com ou sem estampa visual. Posicione a estampa na prévia e personalize imagem e texto.

### 💾 Seus arquivos, no seu computador

Os cadastros ficam na pasta do usuário, com chaves privadas protegidas por senha em PKCS#12. Busque por nome, consulte detalhes, renomeie e exporte pela interface.

### 🎨 Claro ou escuro

Troque o tema em **Exibir → Tema** ou em **Configurações**. Tema, tamanho e posição da janela são lembrados entre execuções.

---

<a id="executar"></a>
## 📦 Executar

Você precisa de **JDK 17 ou superior**, ambiente gráfico e internet no primeiro build para baixar o Maven e as dependências. O Maven Wrapper incluído fixa a versão do Maven; o JDK deve estar instalado e selecionado no ambiente.

Na pasta do projeto, compile, verifique e abra a aplicação:

**Windows — PowerShell**

```powershell
java -version
.\mvnw.cmd clean verify
.\mvnw.cmd compile exec:java
```

**Linux / macOS**

```sh
java -version
sh mvnw clean verify
sh mvnw compile exec:java
```

### Executar ou compartilhar o JAR

O build gera um JAR com as dependências incluídas:

```sh
java -jar target/pki-local-1.0.0-SNAPSHOT.jar
```

Para compartilhar, envie esse JAR. Quem recebe precisa de **Java 17 ou superior** e ambiente gráfico. Não há instalador nesta versão.

<a id="primeiro-uso"></a>
## 🚀 Primeiro uso

1. Abra **Autoridades Raiz → Criar raiz**. Informe nome do cadastro, nome comum (CN), validade e perfil de chave. Defina e confirme a senha do novo PKCS#12.
2. Para criar uma cadeia com intermediária, use **Autoridades Intermediárias** e selecione a raiz criada. A emissão pede a senha da raiz; o novo PKCS#12 tem senha independente.
3. Em **Certificados de Websites**, **Certificados CPF** ou **Certificados CNPJ e selos eletrônicos**, escolha uma emissora válida e preencha os dados do titular. Informe a senha da emissora e defina a senha do novo certificado.
4. Selecione o cadastro e use **Exportar** para obter os arquivos de que precisa. **Detalhes** permite conferir os dados do certificado.

Para assinar um PDF com um P12/PFX que você já possui, vá direto a **Ferramentas → Assinar PDF**.

> [!TIP]
> Guarde as senhas e faça backup dos arquivos. As senhas dos cadastros não são salvas nas preferências nem nos metadados; sem elas, não é possível recuperar as chaves privadas protegidas.

<a id="certificados"></a>
## 🔐 Certificados

### Autoridades raiz e intermediárias

As raízes oferecem **RSA 4096**, **EC Brainpool P512r1** ou **ML-DSA-87** (pós-quântico), com validade padrão de 20 anos. RSA e EC usam assinatura SHA-512; ML-DSA-87 usa sua assinatura própria. Cada criação gera uma nova chave privada.

As intermediárias oferecem **RSA 2048**, **EC P-384** ou **ML-DSA-65** (pós-quântico) e são assinadas por uma raiz local. A validade é limitada a dez anos e ao vencimento da raiz. Elas emitem certificados finais, sem novas intermediárias abaixo delas.

Todas as combinações de perfis de raiz e intermediária são permitidas. O perfil define a chave da nova CA; a assinatura do certificado depende da chave do emissor. Por exemplo: raiz **ML-DSA-87** → intermediária com chave **ML-DSA-65** e certificado assinado com **ML-DSA-87** → certificado final RSA/EC assinado com **ML-DSA-65**. As novas CAs podem emitir os certificados de sites e dos perfis locais ICP-Brasil existentes. As opções e seleções padrão anteriores são preservadas.

As novas identidades mantêm os formatos PEM, DER e PKCS#12. Sua aceitação em programas externos depende do suporte a ML-DSA e à cadeia utilizada. As chaves dos certificados finais e os algoritmos de assinatura de PDFs continuam RSA/EC.

### Websites

Use **EC P-256** (padrão) ou **RSA 2048** para certificados TLS de servidor. O CN é incluído automaticamente no SAN; nomes DNS e IP adicionais podem ser informados um por linha. São aceitos wildcards como `*.exemplo.com`, domínios internacionais e nomes locais. Informe nomes ou IPs sem protocolo ou porta.

A validade padrão é de cinco anos, limitada pela cadeia emissora. A assinatura depende da chave da emissora, independentemente da chave escolhida para o website.

### CPF, CNPJ e selos eletrônicos

| Titular | Perfis disponíveis | Validade máxima no aplicativo |
| --- | --- | --- |
| CPF | A1 e A3 legados | A1: 1 ano; A3: 5 anos |
| CNPJ | A1 e A3 legados, SE-S e SE-H | A1/SE-S: 1 ano; A3/SE-H: 5 anos |

Esses perfis usam **RSA 2048** ou **EC Brainpool P256r1**, com validade também limitada pela cadeia. CPF exige nome, documento e nascimento. CNPJ legado inclui os dados do responsável; selos usam os dados da pessoa jurídica, sem exigir responsável.

**A3 e SE-H são simulações em software**, com chaves exportáveis. Não há integração com tokens, HSMs ou PKCS#11. O perfil SE-H de onze anos não está implementado. Os OIDs de política padrão são marcadores de teste local, sem atribuição oficial.

### Exportações

| Formato | Conteúdo e uso | Disponível para |
| --- | --- | --- |
| Certificado PEM / DER | Certificado público, sem chave privada | Todos os cadastros |
| PKCS#12 — P12/PFX | Chave privada protegida por senha, certificado e cadeia disponível | Todos os cadastros |
| Chave privada PEM / PKCS#8 | Chave com senha própria ou sem senha, conforme a configuração do destino | Websites, CPF e CNPJ/selos |
| Cadeia emissora PEM | Intermediária, quando houver, seguida da raiz | Websites, CPF e CNPJ/selos |
| Fullchain PEM | Certificado final e intermediária, quando houver, sem a raiz | Websites, CPF e CNPJ/selos |

Exportar a chave exige a senha do cadastro. **Renomear** altera apenas o nome de exibição; para mudar CN, validade ou outros dados assinados, crie outro certificado.

<a id="assinar-pdfs"></a>
## 🖊️ Assinar PDFs

1. Em **Ferramentas → Assinar PDF**, escolha o PDF e o arquivo **P12/PFX**, informe a senha e clique em **Carregar certificados**.
2. Selecione um certificado com chave privada. Use **Carregar prévia** para visualizar o documento, navegar pelas páginas e ajustar o zoom; escolher o PDF por **Procurar** já carrega a prévia.
3. Opcionalmente, marque **Incluir estampa visual**. Arraste para posicionar e use o canto inferior direito para redimensionar. Personalize a imagem, o texto complementar e a exibição de CPF/CNPJ.
4. Clique em **Assinar e salvar** e escolha o destino. O nome sugerido termina em `-assinado.pdf`; o original é preservado. Ao concluir, abra o PDF ou sua pasta pela própria janela.

A assinatura usa SHA-256 com RSA ou EC, incluindo Brainpool, e incorpora a cadeia disponível no P12. É possível acrescentar assinaturas por salvamento incremental. A estampa é opcional: sem ela, a assinatura criptográfica permanece no documento.

O certificado deve estar válido e permitir assinatura digital quando houver extensão de uso da chave. PDFs criptografados, certificados ou com campos bloqueados são rejeitados. Esta versão não verifica confiança ou revogação da cadeia e não inclui carimbo do tempo, políticas ICP-Brasil ou validação de longo prazo. Assinar com um certificado local não lhe atribui confiança oficial.

<a id="dados-e-cuidados"></a>
## 💾 Dados e cuidados

Os cadastros ficam em **`${user.home}/.icp-local/`** — normalmente `%USERPROFILE%\.icp-local\` no Windows e `~/.icp-local/` no Linux/macOS:

```text
.icp-local/
├── roots/           Autoridades raiz
├── intermediates/   Autoridades intermediárias
├── websites/        Certificados TLS
├── cpf/             Certificados de pessoa física
└── cnpj/            Certificados de pessoa jurídica e selos
```

Cada cadastro tem uma pasta própria com `identity.p12`, `certificate.pem` e `metadata.properties`. Intermediárias guardam a raiz em `issuer.pem`; websites, CPF e CNPJ/selos guardam a cadeia em `issuers.pem`. Essas cópias permitem exportar a cadeia mesmo após excluir o cadastro da emissora.

- **Backup:** copie a pasta `.icp-local` sem operações em andamento e guarde as senhas separadamente em local seguro.
- **Exclusão:** remove os arquivos daquele cadastro, incluindo a chave privada, após confirmação. Não revoga certificados, não remove exportações anteriores e não apaga cadastros emitidos por ele.
- **Preferências:** tema e geometria da janela usam o armazenamento de preferências do Java, separado da pasta de certificados.
- **Cancelamento:** uma operação criptográfica em andamento pode precisar terminar antes de cancelar ou fechar o aplicativo.

O aplicativo não importa CSR, não instala certificados nos repositórios do sistema e não publica CRL, OCSP ou registros de transparência. URLs configuradas nas extensões dos certificados são apenas gravadas; o aplicativo não as publica nem consulta.

---

<a id="desenvolvimento"></a>
## 🛠️ Desenvolvimento e verificação

| Componente | Função |
| --- | --- |
| Java 17 / Swing | Aplicação desktop e tarefas em segundo plano |
| FlatLaf 3.7 / MigLayout 11.4.2 | Temas, escala e formulários |
| Bouncy Castle 1.86 | Certificados X.509, chaves e PKCS#12 |
| Apache PDFBox 3.0.8 | Prévia e assinatura de PDFs |
| JUnit Jupiter 5.14.1 | Testes automatizados |
| Maven Shade | JAR com dependências incluídas |

O código fica sob `io.github.frota.pkilocal`: `app` inicializa e conecta os serviços, `ui` reúne a janela e os temas, `feature` organiza as funcionalidades e `settings` cuida das preferências. Os textos da interface ficam no bundle `messages.properties`.

Para executar a verificação completa:

```powershell
.\mvnw.cmd clean verify
```

Os testes cobrem validação de entradas, certificados e cadeias, persistência, exportações, senhas, cancelamento, preferências e assinaturas de PDF. Usam diretórios temporários e preferências em memória.

Os testes gráficos são opcionais e exigem uma sessão desktop; abrem janelas temporárias:

```powershell
.\mvnw.cmd '-Ddesktop.smoke=true' '-Dtest=DesktopSmokeTest,RootDesktopSmokeTest,IntermediateDesktopSmokeTest,WebsiteDesktopSmokeTest,IcpDesktopSmokeTest,DateTimeDesktopTest,PdfSignDesktopSmokeTest' test
```

No Linux/macOS, substitua `.\mvnw.cmd` por `sh mvnw`. Para uma revisão manual, abra o JAR, crie e exporte um certificado, assine um PDF, confira os dois temas e reabra a aplicação para verificar as preferências.

## Licença e créditos

O código deste projeto está sob a [licença MIT](LICENSE). Ícones e outros materiais de terceiros seguem suas respectivas licenças; consulte [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
