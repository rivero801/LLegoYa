package backend.llegoya.entregas.entity;

import jakarta.persistence.*;
import java.util.Objects;

@Entity
@Table(name = "vehiculo")
public class Vehiculo {

    @Id
    @Column(name = "cod_matricula", length = 20, nullable = false)
    private String codMatricula;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_deposito", nullable = false)
    private Deposito deposito;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_estado", nullable = false)
    private Estado estado;

    @Column(name = "capacidad_peso", nullable = false)
    private Double capacidadPeso;

    @Column(name = "capacidad_volumen", nullable = false)
    private Double capacidadVolumen;

    public Vehiculo() {
    }

    public Vehiculo(String codMatricula, Deposito deposito, Estado estado,
                    Double capacidadPeso, Double capacidadVolumen) {
        this.codMatricula = codMatricula;
        this.deposito = deposito;
        this.estado = estado;
        this.capacidadPeso = capacidadPeso;
        this.capacidadVolumen = capacidadVolumen;
    }

    public String getCodMatricula() {
        return codMatricula;
    }

    public void setCodMatricula(String codMatricula) {
        this.codMatricula = codMatricula;
    }

    public Deposito getDeposito() {
        return deposito;
    }

    public void setDeposito(Deposito deposito) {
        this.deposito = deposito;
    }

    public Estado getEstado() {
        return estado;
    }

    public void setEstado(Estado estado) {
        this.estado = estado;
    }

    public Double getCapacidadPeso() {
        return capacidadPeso;
    }

    public void setCapacidadPeso(Double capacidadPeso) {
        this.capacidadPeso = capacidadPeso;
    }

    public Double getCapacidadVolumen() {
        return capacidadVolumen;
    }

    public void setCapacidadVolumen(Double capacidadVolumen) {
        this.capacidadVolumen = capacidadVolumen;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Vehiculo vehiculo = (Vehiculo) o;
        return Objects.equals(codMatricula, vehiculo.codMatricula);
    }

    @Override
    public int hashCode() {
        return Objects.hash(codMatricula);
    }

    @Override
    public String toString() {
        return "Vehiculo{" +
                "codMatricula='" + codMatricula + '\'' +
                ", capacidadPeso=" + capacidadPeso +
                ", capacidadVolumen=" + capacidadVolumen +
                '}';
    }
}

