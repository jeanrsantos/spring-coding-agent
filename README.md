### Como instruir o Agente

Quando for enviar a instrução no frontend para criar os planos de implementação (`plano_implementacao_hooks.md` e `plano_implementacao_api.md`), você pode simplificar o seu prompt inicial da seguinte forma:

> "Leia o arquivo `REQUISITOS_HU01.md` localizado na raiz do projeto. Baseado estritamente nas regras contidas nele, gere os planos de implementação de evolução exigidos pelas suas instruções de sistema. Foque primeiro na separação de responsabilidades: o que é entrada via Webhook e o que é consumo/processamento interno."