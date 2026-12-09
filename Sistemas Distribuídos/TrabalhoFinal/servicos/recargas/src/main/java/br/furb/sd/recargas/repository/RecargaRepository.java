package br.furb.sd.recargas.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import br.furb.sd.recargas.entity.Recarga;
import jakarta.persistence.LockModeType;

public interface RecargaRepository extends JpaRepository<Recarga, UUID> {

    /**
     * SELECT ... FOR UPDATE: respostas da Saga, o job de expiração e as ações do usuário
     * sobre a MESMA recarga são serializados, evitando transições conflitantes.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Recarga r where r.id = :id")
    Optional<Recarga> buscarParaAtualizacao(UUID id);

    /** Operações cujo prazo de confirmação expirou. SKIP LOCKED: não espera linhas em uso. */
    @Query(value = """
            SELECT * FROM recarga
            WHERE status IN ('AGUARDANDO_RESERVA', 'AGUARDANDO_PAGAMENTO') AND expira_em < now()
            ORDER BY expira_em
            LIMIT 20
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Recarga> buscarExpiradasParaAtualizacao();

    List<Recarga> findAllByOrderByCriadoEmDesc(Pageable pageable);
}
