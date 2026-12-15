# Auditoria de armazenamento — 2026-11-30
Consulta somente leitura ao projeto Supabase Volt Consumo (ativo).
Tabelas beta_meter_readings, beta_water_readings, meter_readings e water_readings possuem valor, data e usuário, sem referência explícita à foto. unit_meter_readings possui consumer_unit_id, organization_id, billing_cycle_id, source_type e confidence, sem referência explícita à foto.
Único bucket listado: volt-feedback (privado). Contagem de objetos não confirmada por erro da consulta. Não usar anexos de feedback como dataset automaticamente.
## Contrato proposto
Criar armazenamento privado dedicado a medidores, com upload autorizado por organização/unidade, UUID gerado no servidor, tipo de medidor, horário de captura, consentimento/finalidade e vínculo opcional com leitura confirmada. Verificar regras de associação no schema antes de criar políticas. Não expor credenciais no frontend.
Fila separada com identificador de foto e versão do motor únicos; lease expirável, tentativas limitadas, estados pendente/processando/revisão/falha. Worker recebe somente objeto autorizado, não grava tabelas de leituras. Resultados devem permanecer em auditoria até calibração. Exclusão e retenção de imagens precisam respeitar solicitações de titulares.
## Gates
Inspecionar fluxo de captura atual, verificar armazenamento alternativo e autorização por unidade, implementar em ambiente de teste, verificar RLS entre organizações, testar retries e OCR sintético e real. Nenhuma migração aplicada em produção. Nenhuma foto pessoal consultada.
