# Estabilidade / importação rápida
- Seleção direta de XLSX e medição de duração no aparelho. Meta: 130 pedidos em 10 s, ainda não medida.
- Coordenadas importadas e esquema SVG local caso mapa de ruas falhe. Não confundir sequência indicativa com rota viária.
- Status entregue/ocorrência reconhecidos apenas quando explicitamente fornecidos por coluna autorizada; arquivo sem status não identifica entregas antigas. Preserva estados locais.
- Abertura automática e varredura SPX removidas do fluxo normal. Sem autorização e API em lote, nomes e telefones dependem de exportação autorizada. Não dispara mensagens durante importação.
- Prioridade de próxima parada para pedidos confirmados; não constitui otimização viária.
- Não compilado no Android nesta revisão.
