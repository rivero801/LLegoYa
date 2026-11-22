package backend.llegoya.entregas.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Entity
@Table(name = "entrega")
public class Entrega {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_entrega")
    private Integer idEntrega;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cod_matricula", nullable = false)
    private Vehiculo vehiculo;

    @Column(name = "fecha_inicio")
    private LocalDateTime fechaInicio;

    @Column(name = "fecha_fin")
    private LocalDateTime fechaFin;

    @Column(name = "distancia_metros")
    private Double distanciaMetros;

    @Column(name = "duracion_segundos")
    private Double duracionSegundos;

    @OneToMany(mappedBy = "entrega", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("orden ASC")
    private List<Parada> paradas = new ArrayList<>();

    @OneToMany(mappedBy = "entrega", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<HistoricoEstadoEntrega> historicos = new ArrayList<>();

    public Entrega() {
    }

    public Entrega(Vehiculo vehiculo, LocalDateTime fechaInicio, LocalDateTime fechaFin) {
        this.vehiculo = vehiculo;
        this.fechaInicio = fechaInicio;
        this.fechaFin = fechaFin;
    }

    public Integer getIdEntrega() {
        return idEntrega;
    }

    public void setIdEntrega(Integer idEntrega) {
        this.idEntrega = idEntrega;
    }

    public Vehiculo getVehiculo() {
        return vehiculo;
    }

    public void setVehiculo(Vehiculo vehiculo) {
        this.vehiculo = vehiculo;
    }

    public LocalDateTime getFechaInicio() {
        return fechaInicio;
    }

    public void setFechaInicio(LocalDateTime fechaInicio) {
        this.fechaInicio = fechaInicio;
    }

    public LocalDateTime getFechaFin() {
        return fechaFin;
    }

    public void setFechaFin(LocalDateTime fechaFin) {
        this.fechaFin = fechaFin;
    }

    public Double getDistanciaMetros() {
        return distanciaMetros;
    }

    public void setDistanciaMetros(Double distanciaMetros) {
        this.distanciaMetros = distanciaMetros;
    }

    public Double getDuracionSegundos() {
        return duracionSegundos;
    }

    public void setDuracionSegundos(Double duracionSegundos) {
        this.duracionSegundos = duracionSegundos;
    }

    public List<Parada> getParadas() {
        return paradas;
    }

    public void setParadas(List<Parada> paradas) {
        this.paradas = paradas;
    }

    public List<HistoricoEstadoEntrega> getHistoricos() {
        return historicos;
    }

    public void setHistoricos(List<HistoricoEstadoEntrega> historicos) {
        this.historicos = historicos;
    }

    public void addParada(Parada parada) {
        if (parada != null) {
            paradas.add(parada);
            parada.setEntrega(this);
        }
    }

    public void removeParada(Parada parada) {
        if (parada != null) {
            paradas.remove(parada);
            parada.setEntrega(null);
        }
    }

    public void addHistorico(HistoricoEstadoEntrega historico) {
        if (historico != null) {
            historicos.add(historico);
            historico.setEntrega(this);
        }
    }

    /**
     * Retorna el estado vigente actual de la entrega (registro en historicos con fechaFin == null).
     */
    @Transient
    public Estado getEstadoActual() {
        if (historicos == null) {
            return null;
        }
        return historicos.stream()
                .filter(h -> h.getFechaFin() == null)
                .map(HistoricoEstadoEntrega::getEstado)
                .findFirst()
                .orElse(null);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Entrega entrega = (Entrega) o;
        return Objects.equals(idEntrega, entrega.idEntrega);
    }

    @Override
    public int hashCode() {
        return Objects.hash(idEntrega);
    }

    @Override
    public String toString() {
        return "Entrega{" +
                "idEntrega=" + idEntrega +
                ", fechaInicio=" + fechaInicio +
                ", fechaFin=" + fechaFin +
                '}';
    }
}
