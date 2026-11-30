package com.pointregister.catalogue.domain;

/** The type of a field; the CHECKs on template_field and field_definition list the same values (V18). */
public enum FieldType {
    TEXT, LONG_TEXT, INTEGER, DECIMAL, BOOLEAN, DATE, SELECT, MULTI_SELECT;

    public boolean hasOptions() {
        return this == SELECT || this == MULTI_SELECT;
    }
}
