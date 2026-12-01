# Como funciona

Guia de estudo: o que cada parte faz, por que foi feita assim e o que perguntariam numa entrevista sobre ela.

## O problema

Num ERP, a venda só vira documento fiscal quando a NF-e é autorizada pela SEFAZ. No caminho, o
módulo fiscal precisa: calcular os impostos de cada item, pegar o próximo número da série sem
pular nem repetir, montar a chave de acesso, gerar o XML, mandar para a autorização e guardar a
resposta. Depois, se a venda for desfeita, cancelar dentro do prazo.

O Talão faz tudo isso localmente. A SEFAZ é substituída pela `SandboxAuthority`, que roda no
mesmo processo. O XML segue os nomes da NF-e, mas não é assinado nem segue o schema oficial
(ADR 0001).

## Caminho de uma emissão

1. `POST /invoices` chega com o header `Idempotency-Key`.
2. `InvoiceService` calcula o fingerprint (SHA-256 do corpo serializado com as chaves em ordem
   alfabética) e procura `(emitente, chave)`. Se já existe com o mesmo fingerprint, devolve a
   nota antiga com `200`. Se o corpo é diferente, `409`.
3. Valida o formato e calcula os impostos de cada item (`TaxCalculator`). Erro aqui é `422` e
   **nenhum número é consumido**.
4. Abre uma transação:
   - `SeriesCounter.next` trava a linha `(emitente, série)` com `SELECT … FOR UPDATE` e
     incrementa o contador;
   - `AccessKey.build` monta a chave de 44 dígitos;
   - `SandboxAuthority.decide` aplica as regras e devolve protocolo ou rejeição;
   - `InvoiceXml.render` gera o XML com StAX, e o SHA-256 dele é guardado;
   - grava a nota e os itens.
5. Se duas requisições com a mesma chave correrem juntas, a segunda bate na constraint
   `UNIQUE (issuer_id, idempotency_key)`, a transação dela volta (inclusive o número) e ela
   responde como replay.

## Numeração sem buraco (ADR 0002)

Por que não uma `SEQUENCE` do Postgres? Porque sequence não volta no rollback: cada falha deixaria
um número pulado, e número pulado na NF-e precisa ser inutilizado formalmente. Por que não
`max(number) + 1`? Duas transações leem o mesmo máximo ao mesmo tempo.

A linha de contador travada serializa as emissões do mesmo emitente e série. O `INSERT … ON
CONFLICT DO NOTHING` antes do `SELECT … FOR UPDATE` garante que sempre existe uma linha para
travar, mesmo numa série nova (sem isso, duas transações na primeira nota da série não travariam
nada). O teste `NumberingConcurrencyTest` dispara 30 threads e confere que saem exatamente 1..30.

Nota rejeitada fica com o número e status `REJECTED`. Assim a sequência na tabela não tem buraco e
o histórico mostra o que aconteceu.

**Pergunta provável:** "E se a autorização fosse remota?" Não dá para segurar a trava durante uma
chamada de rede. O fluxo viraria: numerar e gravar como `PENDING` numa transação curta, chamar a
SEFAZ fora dela, gravar a resposta depois, com retentativa e consulta pela chave em caso de timeout.

## Impostos em centavos (ADR 0003)

Tudo é `long` em centavos e alíquota em pontos-base (`1800` = 18%). Cada imposto é arredondado
meio-para-cima **por item**: `(base × bp + 5000) / 10000`. Os totais são a soma dos itens, nunca
recalculados sobre o total. Exemplo do teste: três itens de R$ 0,10 com ICMS 18% dão 2 centavos
cada, total 6, embora 18% de 30 centavos fossem 5. É assim que a nota fecha: a soma das linhas é
igual ao total impresso.

Alíquotas do sandbox: ICMS interno 18% fixo; interestadual 7% de Sul/Sudeste (menos ES) para
Norte, Nordeste, Centro-Oeste e ES, 12% nos demais casos; PIS 1,65%; COFINS 7,6%. Emitente do
Simples Nacional não destaca imposto no item (CSOSN 102).

Toda multiplicação e soma usa `Math.multiplyExact`/`addExact`. Estouro vira `422`, nunca um
número negativo.

## Chave de acesso (ADR 0004)

44 dígitos: cUF (2) · AAMM (4) · CNPJ (14) · modelo 55 (2) · série (3) · número (9) · tipo de
emissão 1 (1) · código numérico cNF (8) · DV (1).

O DV é módulo 11: pesos de 2 a 9 da direita para a esquerda, repetindo; `11 − (soma % 11)`, e se
der 10 ou 11 vira 0. O cNF é aleatório (`SecureRandom`) e diferente do número da nota.

CNPJ alfanumérico (a partir de 2026) é aceito para destinatário, mas emitente precisa de CNPJ
numérico, porque o módulo só monta a chave numérica.

## Achar um emitente pelo CNPJ

O CNPJ é único na tabela de emitentes, então um segundo `POST /issuers` com o mesmo CNPJ dá `409`
sem devolver o id. Um cliente que guarda o id do lado dele (a Balaio guarda um por vendedor) pode
perder esse id, por exemplo se o banco dele for recriado. `GET /issuers?cnpj=` resolve: aceita o
CNPJ com ou sem máscara e devolve o emitente, ou `404`. O fluxo do cliente fica "cria; se der 409,
procura".

## Cancelamento

Só nota `AUTHORIZED`, até 24 horas depois da autorização (exatamente 24 h ainda pode; 24 h e 1 s
não), com justificativa de 15 a 255 caracteres depois de tirar os espaços. A linha da nota é
travada com `FOR UPDATE`, então dois cancelamentos simultâneos dão um `200` e um `409`. O XML
original não muda: na NF-e real o cancelamento é um evento separado.

O relógio é um bean `Clock`, e o teste troca por um `MutableClock` para andar no tempo.

## Perguntas para treinar

- Por que validação de formato é `422` e CPF com dígito errado é rejeição `201` numerada?
  (Erro de formato é barrado antes de numerar; regra fiscal vira rejeição registrada com número.)
- O que acontece com o número se o insert falhar depois do `SeriesCounter.next`?
- Por que o fingerprint ordena as propriedades?
- Onde ficaria a assinatura XMLDSig se a integração fosse real?
