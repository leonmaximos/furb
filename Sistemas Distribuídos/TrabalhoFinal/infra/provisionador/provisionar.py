"""
Provisionamento idempotente da infraestrutura AWS (emulada pelo MiniStack).

Cria, nesta ordem:
  1. Filas SQS de entrada de cada microsserviço + DLQ (redrive policy).
  2. Tópico SNS de eventos e assinaturas SQS (fan-out).
  3. Bucket S3 dos comprovantes.
  4. Uma instância RDS PostgreSQL por microsserviço (banco por serviço).

Pode ser executado várias vezes: recursos existentes são reaproveitados.
Todos os nomes vêm de variáveis de ambiente (mesmo código para AWS real).
"""
import json
import os
import sys
import time

import boto3

ENDPOINT = os.environ.get("AWS_ENDPOINT_URL", "http://ministack:4566")
REGIAO = os.environ.get("AWS_REGION", "us-east-1")
MAX_RECEBIMENTOS = os.environ.get("SQS_MAX_RECEBIMENTOS", "4")

FILAS = [
    # (nome, visibility timeout em segundos)
    (os.environ.get("FILA_RECARGAS", "recargas-entrada"), os.environ.get("VISIBILIDADE_RECARGAS", "15")),
    (os.environ.get("FILA_ESTACOES", "estacoes-entrada"), os.environ.get("VISIBILIDADE_ESTACOES", "10")),
    # Pagamentos chama um gateway lento: o visibility timeout precisa ser maior
    # que a latência máxima esperada, senão a mensagem reaparece durante o processamento.
    (os.environ.get("FILA_PAGAMENTOS", "pagamentos-entrada"), os.environ.get("VISIBILIDADE_PAGAMENTOS", "90")),
]
TOPICO = os.environ.get("TOPICO_EVENTOS", "recargas-eventos")
ASSINANTES_TOPICO = [
    os.environ.get("FILA_ESTACOES", "estacoes-entrada"),
    os.environ.get("FILA_PAGAMENTOS", "pagamentos-entrada"),
]
BUCKET = os.environ.get("BUCKET_COMPROVANTES", "comprovantes-recarga-ev")

BANCOS = [
    # (identificador RDS, nome do banco, usuário, senha)
    ("recargas-db", "recargas", os.environ.get("RECARGAS_DB_USER", "recargas"), os.environ.get("RECARGAS_DB_PASSWORD", "recargas123")),
    ("estacoes-db", "estacoes", os.environ.get("ESTACOES_DB_USER", "estacoes"), os.environ.get("ESTACOES_DB_PASSWORD", "estacoes123")),
    ("pagamentos-db", "pagamentos", os.environ.get("PAGAMENTOS_DB_USER", "pagamentos"), os.environ.get("PAGAMENTOS_DB_PASSWORD", "pagamentos123")),
]


def cliente(servico):
    return boto3.client(servico, endpoint_url=ENDPOINT, region_name=REGIAO)


def log(msg):
    print(f"[provisionador] {msg}", flush=True)


def criar_filas(sqs):
    arns = {}
    for nome, visibilidade in FILAS:
        dlq_url = sqs.create_queue(QueueName=f"{nome}-dlq")["QueueUrl"]
        dlq_arn = sqs.get_queue_attributes(QueueUrl=dlq_url, AttributeNames=["QueueArn"])["Attributes"]["QueueArn"]
        url = sqs.create_queue(QueueName=nome)["QueueUrl"]
        # set_queue_attributes torna a operação idempotente mesmo se a fila já existir.
        sqs.set_queue_attributes(QueueUrl=url, Attributes={
            "VisibilityTimeout": str(visibilidade),
            "RedrivePolicy": json.dumps({"deadLetterTargetArn": dlq_arn, "maxReceiveCount": str(MAX_RECEBIMENTOS)}),
        })
        arns[nome] = sqs.get_queue_attributes(QueueUrl=url, AttributeNames=["QueueArn"])["Attributes"]["QueueArn"]
        log(f"fila {nome} (visibilidade={visibilidade}s, DLQ={nome}-dlq após {MAX_RECEBIMENTOS} recebimentos)")
    return arns


def criar_topico(sns, sqs, arns_filas):
    topico_arn = sns.create_topic(Name=TOPICO)["TopicArn"]
    existentes = {s["Endpoint"] for s in sns.list_subscriptions_by_topic(TopicArn=topico_arn).get("Subscriptions", [])}
    for fila in ASSINANTES_TOPICO:
        fila_arn = arns_filas[fila]
        # Política que permite ao SNS escrever na fila (exigida na AWS real).
        politica = {
            "Version": "2012-10-17",
            "Statement": [{
                "Effect": "Allow", "Principal": {"Service": "sns.amazonaws.com"},
                "Action": "sqs:SendMessage", "Resource": fila_arn,
                "Condition": {"ArnEquals": {"aws:SourceArn": topico_arn}},
            }],
        }
        url = sqs.get_queue_url(QueueName=fila)["QueueUrl"]
        sqs.set_queue_attributes(QueueUrl=url, Attributes={"Policy": json.dumps(politica)})
        if fila_arn not in existentes:
            # RawMessageDelivery: a fila recebe o envelope original, sem o invólucro JSON do SNS.
            sns.subscribe(TopicArn=topico_arn, Protocol="sqs", Endpoint=fila_arn,
                          Attributes={"RawMessageDelivery": "true"})
        log(f"tópico {TOPICO} -> fila {fila}")


def criar_bucket(s3):
    nomes = {b["Name"] for b in s3.list_buckets().get("Buckets", [])}
    if BUCKET not in nomes:
        s3.create_bucket(Bucket=BUCKET)
    log(f"bucket s3://{BUCKET}")


def criar_bancos(rds):
    existentes = {d["DBInstanceIdentifier"] for d in rds.describe_db_instances().get("DBInstances", [])}
    for ident, nome, usuario, senha in BANCOS:
        if ident not in existentes:
            rds.create_db_instance(
                DBInstanceIdentifier=ident, Engine="postgres", EngineVersion="16",
                DBInstanceClass="db.t3.micro", AllocatedStorage=20, DBName=nome,
                MasterUsername=usuario, MasterUserPassword=senha,
            )
            log(f"RDS {ident}: criação solicitada")
    limite = time.time() + 240
    pendentes = [b[0] for b in BANCOS]
    while pendentes and time.time() < limite:
        for ident in list(pendentes):
            inst = rds.describe_db_instances(DBInstanceIdentifier=ident)["DBInstances"][0]
            if inst["DBInstanceStatus"] == "available":
                log(f"RDS {ident}: disponível em {inst['Endpoint']['Address']}:{inst['Endpoint']['Port']}")
                pendentes.remove(ident)
        if pendentes:
            time.sleep(2)
    if pendentes:
        raise RuntimeError(f"instâncias RDS não ficaram disponíveis: {pendentes}")


def main():
    for tentativa in range(60):
        try:
            sqs = cliente("sqs")
            sqs.list_queues()
            break
        except Exception as erro:  # MiniStack ainda iniciando
            log(f"aguardando MiniStack ({erro.__class__.__name__})")
            time.sleep(2)
    else:
        sys.exit("MiniStack indisponível")

    arns = criar_filas(sqs)
    criar_topico(cliente("sns"), sqs, arns)
    criar_bucket(cliente("s3"))
    criar_bancos(cliente("rds"))
    log("infraestrutura pronta")


if __name__ == "__main__":
    main()
