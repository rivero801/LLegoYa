package backend.llegoya.pedidos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "direccion")
public class Direccion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_direccion")
    private Integer idDireccion;

    @Column(name = "calle", nullable = false, length = 255)
    private String calle;

    @Column(name = "altura", nullable = false)
    private Integer altura;

    @Column(name = "piso", length = 50)
    private String piso;

    @Column(name = "departamento", length = 50)
    private String departamento;

    @Column(name = "barrio", length = 100)
    private String barrio;

    @Column(name = "ciudad", nullable = false, length = 100)
    private String ciudad;

    @Column(name = "provincia", nullable = false, length = 100)
    private String provincia;

    @Column(name = "codigo_postal", length = 20)
    private String codigoPostal;

    @Column(name = "longitud")
    private Double longitud;

    @Column(name = "latitud")
    private Double latitud;

    protected Direccion() {
    }

    public Direccion(String calle, Integer altura, String piso, String departamento,
                     String barrio, String ciudad, String provincia, String codigoPostal,
                     Double latitud, Double longitud) {
        this.calle = calle;
        this.altura = altura;
        this.piso = piso;
        this.departamento = departamento;
        this.barrio = barrio;
        this.ciudad = ciudad;
        this.provincia = provincia;
        this.codigoPostal = codigoPostal;
        this.latitud = latitud;
        this.longitud = longitud;
    }

    public Integer getIdDireccion() { return idDireccion; }
    public String getCalle() { return calle; }
    public Integer getAltura() { return altura; }
    public String getPiso() { return piso; }
    public String getDepartamento() { return departamento; }
    public String getBarrio() { return barrio; }
    public String getCiudad() { return ciudad; }
    public String getProvincia() { return provincia; }
    public String getCodigoPostal() { return codigoPostal; }
    public Double getLongitud() { return longitud; }
    public Double getLatitud() { return latitud; }

    public void setIdDireccion(Integer idDireccion) { this.idDireccion = idDireccion; }
    public void setCalle(String calle) { this.calle = calle; }
    public void setAltura(Integer altura) { this.altura = altura; }
    public void setPiso(String piso) { this.piso = piso; }
    public void setDepartamento(String departamento) { this.departamento = departamento; }
    public void setBarrio(String barrio) { this.barrio = barrio; }
    public void setCiudad(String ciudad) { this.ciudad = ciudad; }
    public void setProvincia(String provincia) { this.provincia = provincia; }
    public void setCodigoPostal(String codigoPostal) { this.codigoPostal = codigoPostal; }
    public void setLongitud(Double longitud) { this.longitud = longitud; }
    public void setLatitud(Double latitud) { this.latitud = latitud; }
}
