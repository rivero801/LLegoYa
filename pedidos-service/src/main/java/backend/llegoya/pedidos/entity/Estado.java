package backend.llegoya.pedidos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "estado", uniqueConstraints = @UniqueConstraint(
        name = "uq_estado_nombre_ambito", columnNames = {"nombre", "ambito"}))
public class Estado {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_estado")
    private Integer idEstado;

    @Column(name = "nombre", nullable = false, length = 50)
    private String nombre;

    @Column(name = "ambito", nullable = false, length = 50)
    private String ambito;

    protected Estado() {
    }

    public Estado(String nombre, String ambito) {
        this.nombre = nombre;
        this.ambito = ambito;
    }

    public Integer getIdEstado() {
        return idEstado;
    }

    public String getNombre() {
        return nombre;
    }

    public String getAmbito() {
        return ambito;
    }
}
