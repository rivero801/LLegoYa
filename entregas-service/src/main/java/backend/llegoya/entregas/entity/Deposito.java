package backend.llegoya.entregas.entity;

import jakarta.persistence.*;
import java.util.Objects;

@Entity
@Table(name = "deposito")
public class Deposito {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_deposito")
    private Integer idDeposito;

    @Column(name = "nombre", nullable = false)
    private String nombre;

    @Column(name = "activo", nullable = false)
    private Boolean activo = true;

    @ManyToOne(fetch = FetchType.LAZY, cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @JoinColumn(name = "id_direccion", nullable = false)
    private Direccion direccion;

    public Deposito() {
    }

    public Deposito(String nombre, Boolean activo, Direccion direccion) {
        this.nombre = nombre;
        this.activo = activo != null ? activo : true;
        this.direccion = direccion;
    }

    public Integer getIdDeposito() {
        return idDeposito;
    }

    public void setIdDeposito(Integer idDeposito) {
        this.idDeposito = idDeposito;
    }

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public Boolean getActivo() {
        return activo;
    }

    public void setActivo(Boolean activo) {
        this.activo = activo;
    }

    public Direccion getDireccion() {
        return direccion;
    }

    public void setDireccion(Direccion direccion) {
        this.direccion = direccion;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Deposito deposito = (Deposito) o;
        return Objects.equals(idDeposito, deposito.idDeposito);
    }

    @Override
    public int hashCode() {
        return Objects.hash(idDeposito);
    }

    @Override
    public String toString() {
        return "Deposito{" +
                "idDeposito=" + idDeposito +
                ", nombre='" + nombre + '\'' +
                ", activo=" + activo +
                '}';
    }
}
