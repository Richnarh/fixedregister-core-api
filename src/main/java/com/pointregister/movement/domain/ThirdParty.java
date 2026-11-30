package com.pointregister.movement.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/**
 * A repairer, customer, contractor, lessor, government agency or individual outside the platform who may hold the
 * organisation's assets for a while (a THIRD_PARTY movement). Closed ones stay for history but take no new movements.
 */
@Entity
@Table(name = "third_party")
public class ThirdParty extends OrganisationRecord {
    public enum Type { VENDOR_REPAIRER, CUSTOMER, CONTRACTOR, LESSOR, GOVERNMENT_AGENCY, INDIVIDUAL }


    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Type type;

    public static final String _contactPerson = "contactPerson";
    @Column(name = "contact_person")
    private String contactPerson;

    public static final String _phone = "phone";
    @Column(name = "phone")
    private String phone;

    public static final String _email = "email";
    @Column(name = "email")
    private String email;

    public static final String _digitalAddress = "digitalAddress";
    @Column(name = "digital_address")
    private String digitalAddress;

    public static final String _notes = "notes";
    @Column(name = "notes")
    private String notes;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;


    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public String getContactPerson() {
        return contactPerson;
    }

    public void setContactPerson(String contactPerson) {
        this.contactPerson = contactPerson;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getDigitalAddress() {
        return digitalAddress;
    }

    public void setDigitalAddress(String digitalAddress) {
        this.digitalAddress = digitalAddress;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<ThirdParty> query(EntityManager em) {
        return new QueryBuilder<>(em, ThirdParty.class);
    }
}
