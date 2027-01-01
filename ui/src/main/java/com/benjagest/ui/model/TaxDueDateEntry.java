package com.benjagest.ui.model;

/** Vencimiento del calendario fiscal. {@code applies}: toca a esta empresa por su
 *  tipo y actividad. {@code payable}: modelo en el que se ingresa dinero. */
public record TaxDueDateEntry(
        String taxModelCode,
        String taxModelName,
        int periodYear,
        Integer periodQuarter,
        Integer periodMonth,
        String deadlineAt,
        boolean applies,
        boolean payable
) {}
