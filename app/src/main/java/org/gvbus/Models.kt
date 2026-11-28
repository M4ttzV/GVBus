package org.gvbus

data class PontoParada(
    val id: Int,
    val identificador: String,
    val logradouro: String,
    val municipio: String,
    val descricao: String,
    val latitude: Double,
    val longitude: Double
)

data class TrechoBandeira(
    val localizacao: Double,
    val bandeira: String
)

data class ItinerarioInfo(
    val id: Int,
    val linhaId: Int,
    val identificadorLinha: String,
    val bandeira: String,
    val observacaoLinha: String,
    val bandeiras: Array<TrechoBandeira>
)

data class EstimativaItem(
    val itinerarioId: Int,
    val veiculo: String,
    val horarioNaOrigem: Long,
    val busStopPosition: Double,
    val arCondicionado: Boolean,
    val wifi: Boolean,
    val acessibilidade: Boolean
)

data class LinhaAgrupada(
    val linhaId: Int,
    val identificadorLinha: String,
    val bandeira: String,
    val observacaoLinha: String,
    val proximasViagens: Array<EstimativaItem>
)

data class LinhaCeturb(
    val codigoOriginal: String,
    val linha: String,
    val descricao: String
)

data class PartidaCeturb(
    val tpHorario: Int,
    val terminalSeq: Int,
    val descTerminal: String,
    val horaSaida: String,
    val tipoOrientacao: String
)

data class PrevisaoResultado(
    val grupos: Array<LinhaAgrupada>,
    val diffServidorMs: Long,
    val erro: String?
)
