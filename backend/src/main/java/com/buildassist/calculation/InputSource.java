package com.buildassist.calculation;

public enum InputSource {
    CUSTOMER_DESCRIPTION,
    CONTRACTOR_NOTE,
    /** Legacy values retained so previously stored quote snapshots remain readable. */
    @Deprecated
    CUSTOMER_EMAIL,
    @Deprecated
    CUSTOMER_SUPPLEMENT,
    CATALOG_DEFAULT,
    CONTRACTOR_PROFILE,
    AI_INFERENCE,
    AI_ASSUMPTION,
    USER_OVERRIDE;

    public boolean isCustomerDescription() {
        return this == CUSTOMER_DESCRIPTION || this == CUSTOMER_EMAIL;
    }

    public boolean isContractorNote() {
        return this == CONTRACTOR_NOTE || this == CUSTOMER_SUPPLEMENT;
    }

    public boolean isProvidedText() {
        return isCustomerDescription() || isContractorNote();
    }
}
