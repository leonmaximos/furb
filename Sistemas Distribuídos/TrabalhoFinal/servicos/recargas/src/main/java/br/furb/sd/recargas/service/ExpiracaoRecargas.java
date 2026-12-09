package br.furb.sd.recargas.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import br.furb.sd.recargas.entity.Recarga;
import br.furb.sd.recargas.repository.RecargaRepository;

/**
 * Timeout da Saga: operações que não concluíram a etapa atual dentro do prazo viram EXPIRADA e
 * disparam as compensações (F7). O prazo fica persistido (coluna expira_em), então sobrevive
 * a reinícios do serviço.
 */
@Component
public class ExpiracaoRecargas {

    private final RecargaRepository recargas;
    private final SagaRecarga saga;

    public ExpiracaoRecargas(RecargaRepository recargas, SagaRecarga saga) {
        this.recargas = recargas;
        this.saga = saga;
    }

    @Scheduled(fixedDelay = 1000)
    @Transactional
    public void expirarVencidas() {
        for (Recarga r : recargas.buscarExpiradasParaAtualizacao()) {
            saga.expirar(r);
        }
    }
}
