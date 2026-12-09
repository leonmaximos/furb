package br.furb.sd.recargas.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import br.furb.sd.recargas.entity.EventoRecarga;

public interface EventoRecargaRepository extends JpaRepository<EventoRecarga, Long> {

    List<EventoRecarga> findByRecargaIdOrderByIdAsc(UUID recargaId);

    List<EventoRecarga> findAllByOrderByIdDesc(Pageable pageable);

    long countByTipo(String tipo);
}
