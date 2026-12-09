package br.furb.sd.estacoes.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import br.furb.sd.estacoes.entity.Reserva;
import br.furb.sd.estacoes.entity.StatusReserva;
import jakarta.persistence.LockModeType;

public interface ReservaRepository extends JpaRepository<Reserva, UUID> {

    boolean existsByOperacaoId(String operacaoId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reserva r where r.operacaoId = :operacaoId")
    Optional<Reserva> buscarParaAtualizacao(String operacaoId);

    List<Reserva> findByStatus(StatusReserva status);
}
