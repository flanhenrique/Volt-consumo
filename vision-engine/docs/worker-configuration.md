# QueueWorker — homologação
O worker Java usa JDBC PostgreSQL e HTTPS para buscar objetos do bucket privado volt-meter-images. A fila SQL é um protótipo não aplicado. A chave de objeto esperada é organization_id/consumer_unit_id/photo_id.ext, construída por servidor autorizado. Conferência de identificadores no worker não substitui autorização de upload e acesso no banco/storage.
## Configuração
VISION_SHADOW_ENABLED=true (ausente por padrão)
VISION_STORAGE_URL=https://<projeto-de-teste>.supabase.co
VISION_STORAGE_TOKEN e VISION_STORAGE_API_KEY: credenciais de teste mantidas em secret manager, com acesso mínimo ao bucket.
VISION_JDBC_URL: URL PostgreSQL de teste com TLS e verificação de certificado (sslmode=verify-full).
VISION_DB_USER e VISION_DB_PASSWORD: papel dedicado sem acesso de escrita às leituras oficiais.
Instalar Java 21, Tesseract, e driver PostgreSQL JDBC em versão fixada e revisada. Compilar javac -d out src/*.java e executar java -cp "out:postgresql.jar" QueueWorker (no Windows usar ;).
O Dockerfile empacota o driver JDBC da distribuição e inicia QueueWorker por padrão. O modo pasta local pode ser executado com docker run e argumentos VoltVision /data/inbox /data/audit. O driver ainda precisa de pinagem e revisão de segurança antes da produção.
## Gates antes de ativar
Criar ambiente de teste, bucket privado e políticas vinculadas à autorização real por unidade; testar enqueue autorizado, grants do worker, RLS, downloads, falhas e leases expirados. Validar TLS, timeout e consumo de recursos; testar exclusão de dados e retenção. O worker não modifica leituras oficiais. Todos os resultados requerem revisão humana.
Nunca configurar credenciais de produção ou executar processamento histórico até homologação. Não há evidência de fotos antigas armazenadas. Não usar bucket de feedback como substituto.
