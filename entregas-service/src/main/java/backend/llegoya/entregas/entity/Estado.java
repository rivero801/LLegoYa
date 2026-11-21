package backend.llegoya.entregas.entity;

import jakarta.persistence.*;
import java.util.Objects;

@Entity
@Table(name = "estado")
public class Estado {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_estado")
    private Integer idEstado;

    @Column(name = "nombre", nullable = false, length = 50)
    private String nombre;

    @Column(name = "ambito", nullable = false, length = 50)
    private String ambito;

    public Estado() {
    }

    public Estado(String nombre, String ambito) {
        this.nombre = nombre;
        this.ambito = ambito;
    }

    public Estado(Integer idEstado, String nombre, String ambito) {
        this.idEstado = idEstado;
        this.nombre = nombre;
        this.ambito = ambito;
    }

    public Integer getIdEstado() {
        return idEstado;
    }

    public void setIdEstado(Integer idEstado) {
        this.idEstado = idEstado;
    }

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public String getAmbito() {
        return ambito;
    }

    public void setAmbito(String ambito) {
        this.ambito = ambito;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Estado estado = (Estado) o;
        if (idEstado != null && estado.idEstado != null) {
            return Objects.equals(idEstado, estado.idEstado);
        }
        return Objects.equals(nombre, estado.nombre) && Objects.equals(ambito, estado.ambito);
    }

    @Override
    public int hashCode() {
        return idEstado != null ? Objects.hash(idEstado) : Objects.hash(nombre, ambito);
    }

    @Override
    public String toString() {
        return "Estado{" +
                "idEstado=" + idEstado +
                ", nombre='" + nombre + '\'' +
                ", ambito='" + ambito + '\'' +
                '}';
    }
}
