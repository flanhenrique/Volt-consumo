# VOLT Vision Engine 1.0 — protótipo Java 21
Modo sombra obrigatório: não escreve leituras oficiais. O PWA existente usa Supabase; a integração será por adaptador servidor, nunca pela chave service_role no navegador.
## Execução
Instale Java 21 e Tesseract 5. Compile: javac -d out src/VoltVision.java
Execute: java -cp out VoltVision inbox audit
O processo verifica a pasta inbox a cada 60 segundos. Cada imagem deve ter nome UUID e extensão png/jpg/jpeg; a pasta deve ser privada e alimentada por um adaptador autorizado. Resultados ficam em audit, separados por hash de conteúdo e identificador. Não use fotos reais até implementar autorização por usuário e medidor.
## Limites
OCR experimental de quadro inteiro, sem classificação, segmentação ou interpretação de unidades. O OCR bem-sucedido exige revisão. A fila registra imagens inválidas como rejeitadas, sem repetir o processamento. Não há garantia de precisão. Não há integração Supabase nem deploy nesta etapa.
## Próximos gates
Inventariar storage e esquema sem expor dados; criar fila transacional com leases, retry e RLS; implementar recorte do visor, OpenCV e classificação; interpretar kWh/m³ e casas decimais; comparar com leituras verificadas; calibrar precisão por modelo; executar testes de isolamento e regressão. Não promover automaticamente.

Fotos PNG ou JPEG devem ter conteúdo compatível com a extensão, tamanho de até 10 MB, no máximo 12.000 pixels por lado e 20 megapixels no total. O motor verifica a decodificação antes de chamar o Tesseract.
