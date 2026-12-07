package org.openxava.test.converters;

import jakarta.persistence.*;

@Converter
public class RegionsConverter implements AttributeConverter<String[], String> {

    @Override
    public String convertToDatabaseColumn(String[] value) {
        if (value == null) return "";
        StringBuffer dbValue = new StringBuffer();
        for (int i = 0; i < value.length; i++) {
            dbValue.append(value[i]);
        }
        return dbValue.toString();
    }

    @Override
    public String[] convertToEntityAttribute(String dbValue) {
        if (dbValue == null) return new String[0];
        String [] javaValue = new String [dbValue.length()];
        for (int i = 0; i < javaValue.length; i++) {
            javaValue[i] = String.valueOf(dbValue.charAt(i));
        }
        return javaValue;
    }

}
