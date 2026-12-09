package br.furb.sd.estacoes.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import br.furb.sd.estacoes.entity.Carregador;
import br.furb.sd.estacoes.entity.StatusCarregador;

public interface CarregadorRepository extends JpaRepository<Carregador, Long> {

    /** Escolha determinística: o carregador compatível livre de maior potência (empate: menor id). */
    Optional<Carregador> findFirstByEstacaoIdAndTipoConectorAndStatusOrderByPotenciaMaximaKwDescIdAsc(
            Long estacaoId, String tipoConector, StatusCarregador status);

    List<Carregador> findAllByOrderByEstacaoIdAscIdAsc();
}
