package br.furb.sd.estacoes.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import br.furb.sd.estacoes.entity.Estacao;
import jakarta.persistence.LockModeType;

public interface EstacaoRepository extends JpaRepository<Estacao, Long> {

    /**
     * SELECT ... FOR UPDATE na linha da estação. Serializa as alocações de uma mesma estação
     * entre TODAS as réplicas (o lock é do PostgreSQL, não da JVM), garantindo que a soma das
     * potências nunca ultrapasse a capacidade e que um carregador não seja reservado duas vezes.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Estacao e where e.id = :id")
    Optional<Estacao> buscarParaAtualizacao(Long id);
}
