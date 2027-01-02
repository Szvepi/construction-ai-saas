export type EmailSummary = {
  id: number;
  subject: string;
  fromAddress: string;
  receivedAt: string;
  modifiedAt: string;
  replied: boolean;
  category: "QUOTE_REQUEST" | "SPAM" | "OTHER" | "CLASSIFICATION_REVIEW" | "UNCLASSIFIED";
  draftStatus: "DRAFT" | "PENDING_REVIEW" | "READY" | "SENT" | null;
  hasSentQuote: boolean;
  quoteResponseStatus: "ACCEPTED" | "REJECTED" | null;
  classificationStatus: "PENDING" | "RETRY" | "PROCESSING" | "CLASSIFIED" | "REVIEW" | "FAILED" | "LEGACY";
  classificationReason: string | null;
  classificationEvidence: string | null;
  source: "GMAIL" | "MANUAL";
};

export type EmailSearchResponse = {
  content: EmailSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  categoryCounts: Record<EmailSummary["category"], number>;
  reviewCount: number;
  quoteLifecycleCounts: Record<
    "QUOTE_IN_PROGRESS" | "QUOTE_SENT" | "QUOTE_ACCEPTED" | "QUOTE_REJECTED",
    number
  >;
};

export type EmailDetail = EmailSummary & {
  bodyText: string;
  customerEmail: string | null;
  additionalNotes: string | null;
  draftEmail?: GenerateDraftResponse | null;
};

export type UpdateManualRequestTextResponse = {
  id: number;
  bodyText: string;
};

export type AppFeatures = {
  gmailEnabled: boolean;
};

export type GmailStatus = {
  connected: boolean;
  gmailAddress: string | null;
  reconnectRequired: boolean;
};

export type QuoteSetupStatus = {
  companyProfileComplete: boolean;
  catalogReady: boolean;
  quoteGenerationEnabled: boolean;
  missingRequirements: ("COMPANY_PROFILE" | "CATALOG")[];
};

export type CalculationStatus = "VALID" | "ESTIMATE" | "NEEDS_INPUT" | "NEEDS_REVIEW" | "INVALID";
export type WorkRecognitionStatus = "MAPPED" | "PARTIALLY_MAPPED" | "UNMAPPED" | "NEEDS_REVIEW";
export type SettlementMode =
  | "MATERIAL_AND_LABOR"
  | "LABOR_ONLY"
  | "CUSTOMER_SUPPLIED_MATERIAL"
  | "UNSPECIFIED";
export type CalculationInputSource =
  | "CUSTOMER_DESCRIPTION"
  | "CONTRACTOR_NOTE"
  | "CUSTOMER_EMAIL"
  | "CUSTOMER_SUPPLEMENT"
  | "CATALOG_DEFAULT"
  | "CONTRACTOR_PROFILE"
  | "AI_INFERENCE"
  | "AI_ASSUMPTION"
  | "USER_OVERRIDE";

export type SnapshotQuantity = {value: number; unit: string};

export type DraftQuoteSnapshot = {
  schemaVersion: number;
  fingerprint: string;
  workItems: {
    workId: string;
    originalRequest: string;
    source: CalculationInputSource;
    sourceEvidence: string | null;
    customerRequestedQuantity: SnapshotQuantity | null;
    customerRequestedUnit: string | null;
    settlementMode: SettlementMode;
    recognitionStatus: WorkRecognitionStatus;
    suggestedCatalogItemId: number | null;
    explanation: string | null;
    explicitlyRequested: boolean;
    assumptions: string[];
    missingParameters: string[];
    unmappedLines: {
      unmappedId: string | null;
      explanation: string | null;
      reason: string;
      assumptions: string[];
    }[];
    clarificationQuestions: {
      clarificationId: string;
      lineItemId: string;
      parameterId: string;
      unit: string;
      question: string;
      status: "OPEN" | "ANSWERED" | "SITE_VISIT_REQUIRED";
    }[];
  }[];
  lineItems: {
    lineItemId: string;
    workId: string;
    catalogItemId: number | null;
    catalogItem: {
      name: string;
      unit: string;
      itemType: CatalogItemType;
      netSellingUnitPrice: number;
      netProcurementUnitCost: number | null;
      estimatedOwnLaborUnitCost: number | null;
      calculationConfig: CatalogCalculationConfig | null;
    } | null;
    settlementMode: SettlementMode;
    requirements: {
      requirementId: string;
      component: "MATERIAL" | "LABOR" | "OTHER";
      requiredQuantity: SnapshotQuantity | null;
      allowanceAdjustedQuantity: SnapshotQuantity | null;
      procurementQuantity: SnapshotQuantity | null;
      customerChargeQuantity: SnapshotQuantity | null;
      netUnitCost: number | null;
      directCost: number | null;
    }[];
    calculationPlan: {
      inputs: {
        id: string | null;
        value: number | null;
        unit: string | null;
        source: CalculationInputSource;
        approved: boolean;
        evidence: string | null;
      }[];
      steps: {
        id: string | null;
        operation: string | null;
        operands: string[] | null;
        outputUnit: string | null;
        scale: number | null;
        roundingMode: string | null;
      }[];
      outputReference: string | null;
      reviewReasons: string[];
    } | null;
    calculationResult: {
      status: CalculationStatus;
      quantity: SnapshotQuantity | null;
      issues: {code: string; message: string; reference: string | null}[];
      trace: {stepId: string; operation: string; operands: string[]; result: SnapshotQuantity}[];
    };
    manualNetUnitPrice?: number | null;
    manualPriceReason?: string | null;
    userOverrideLine: boolean;
    requiredQuantity: SnapshotQuantity | null;
    procurementQuantity: SnapshotQuantity | null;
    customerChargeQuantity: SnapshotQuantity | null;
    userOverrideQuantity: SnapshotQuantity | null;
    assumptionsApproved: boolean;
    approvedFingerprint: string | null;
    explanation: string | null;
    netLineTotal: number | null;
    chargeable: boolean;
    procurementPackageCount: SnapshotQuantity | null;
    assumptions: string[];
    procurementOutputReference: string | null;
    procurementPackageCountReference: string | null;
  }[];
};

export type GenerateDraftResponse = {
  draftId: number;
  draftBody: string;
  unmappedRequests?: string[];
  reviewWarnings?: string[];
  lineItems?: DraftLineItem[];
  clientName?: string | null;
  additionalNotes?: string | null;
  includeAdditionalNotes: boolean;
  vatRegistered: boolean;
  coverageItems?: CoverageWorkItem[];
  coverageWarnings?: CoverageWarning[];
  analysisFresh?: boolean;
  quoteEmailSent?: boolean;
  quoteSnapshot?: DraftQuoteSnapshot | null;
  calculationStatus?: CalculationStatus;
  netQuotePrice?: number | null;
  taxRegime?: "AAM" | "VAT_REGISTERED" | "REVERSE_CHARGE_UNSUPPORTED";
  vatRate?: number | null;
  vatAmount?: number | null;
  grossQuotePrice?: number | null;
  taxConfigurationValid?: boolean;
  draftVersion?: number;
};

export type CalculationParameter = {
  id: string;
  value: number | null;
  unit: string;
  source: CalculationInputSource;
  approved: boolean;
  rejected: boolean;
};

export type DraftLineItem = {
  name: string;
  unit: string;
  quantity: number | null;
  unitPrice: number;
  subtotal: number | null;
  lineItemId?: string;
  catalogItemId?: number | null;
  priceBasis: "NET";
  priceOverridden?: boolean;
  priceOverrideReason?: string | null;
  catalogUnitPrice?: number | null;
  assumptionsApproved?: boolean;
  calculationParameters?: CalculationParameter[];
  userOverrideLine?: boolean;
  itemType?: CatalogItemType | null;
};

export type AnalysisResponse = {
  draftId: number;
  clientName: string | null;
  lineItems: DraftLineItem[];
  unmappedRequests: string[];
  reviewWarnings: string[];
  additionalNotes: string | null;
  includeAdditionalNotes: boolean;
  vatRegistered: boolean;
  coverageItems: CoverageWorkItem[];
  coverageWarnings: CoverageWarning[];
  analysisFresh: boolean;
  quoteSnapshot?: DraftQuoteSnapshot | null;
  calculationStatus?: CalculationStatus;
  netQuotePrice?: number | null;
  taxRegime?: "AAM" | "VAT_REGISTERED" | "REVERSE_CHARGE_UNSUPPORTED";
  vatRate?: number | null;
  vatAmount?: number | null;
  grossQuotePrice?: number | null;
  taxConfigurationValid?: boolean;
  draftVersion?: number;
};

export type WorkMappingPreviewResponse = {
  workId: string;
  unmappedId: string | null;
  catalogItemId: number;
  catalogItemName: string;
  outputUnit: string;
  parameters: {
    id: string;
    label: string;
    unit: string;
    displayUnit: string;
    value: number | null;
    displayValue: number | null;
    required: boolean;
    source: CalculationInputSource;
    editable: boolean;
  }[];
  calculationStatus: CalculationStatus;
  issues: {code: string; message: string; reference: string | null}[];
};

export type CoverageStatus = "INCLUDED" | "NEEDS_REVIEW" | "MISSING" | "EXCLUDED";

export type CoverageWorkItem = {
  workId: string;
  name: string;
  explanation: string;
  source: "CUSTOMER_DESCRIPTION" | "CONTRACTOR_NOTE" | "UNKNOWN";
  quantity: number | null;
  unit: string | null;
  status: CoverageStatus;
  linkedLineItemId: string | null;
  userConfirmed: boolean;
  linkedLineItemIds?: string[];
  recognitionStatus?: WorkRecognitionStatus;
  calculationStatus?: CalculationStatus | null;
};

export type CoverageWarning = {
  warningId: string;
  text: string;
  acknowledged: boolean;
};

export type CoverageResponse = {
  workItems: CoverageWorkItem[];
  warnings: CoverageWarning[];
  analysisFresh: boolean;
  unresolvedIssues: string[];
  quoteFingerprint: string;
};

export type FinalizeDraftRequest = {
  clientName: string | null;
  lineItems: DraftLineItem[];
  additionalNotes?: string | null;
  includeAdditionalNotes?: boolean;
  confirmIncomplete?: boolean;
  confirmedFingerprint?: string | null;
  expectedVersion?: number;
  settlementModes?: Record<string, SettlementMode>;
};

export type SaveDraftRequest = {
  clientName: string | null;
  lineItems: DraftLineItem[];
  additionalNotes?: string | null;
  includeAdditionalNotes?: boolean;
  expectedVersion?: number;
  settlementModes?: Record<string, SettlementMode>;
};

export type ClarificationAction = "PROVIDE_VALUE" | "ACCEPT_ESTIMATE" | "SITE_VISIT_REQUIRED";

export type CatalogItemType = "MATERIAL" | "LABOR" | "COMBINED" | "OTHER";

export type CatalogCalculationConfig = {
  allowedCalculations: string[];
  defaultParameters: Record<string, {value: number; unit: string; source: string}>;
  parameterConstraints: Record<string, {
    unit: string;
    required: boolean;
    minimum: number | null;
    maximum: number | null;
  }>;
  materialAllowancePercent: number | null;
  roundingPolicy: {scale: number; mode: string} | null;
};

export type CatalogItem = {
  id: number;
  name: string;
  netSellingUnitPrice: number;
  unit: string;
  itemType: CatalogItemType;
  netProcurementUnitCost: number | null;
  estimatedOwnLaborUnitCost: number | null;
  calculationConfig: CatalogCalculationConfig | null;
  createdAt: string;
};

export type CompanyProfile = {
  companyName: string;
  legalForm: string;
  taxNumber: string;
  euTaxNumber: string | null;
  offerorName: string | null;
  offerorPhone: string | null;
  country: string;
  postalCode: string;
  city: string;
  streetName: string;
  streetType: string;
  houseNumber: string;
  building: string | null;
  staircase: string | null;
  floor: string | null;
  door: string | null;
  vatRegistered: boolean;
  taxRegime: "AAM" | "VAT_REGISTERED" | "REVERSE_CHARGE_UNSUPPORTED";
  vatRate: number | null;
  offerTerms: string | null;
  contactEmail: string | null;
};

export type SaveCompanyProfileRequest = Omit<CompanyProfile, "country" | "contactEmail">;
