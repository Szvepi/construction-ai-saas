import {UNIT_DESCRIPTIONS, UNIT_LABELS, UNIT_OPTIONS} from "@/lib/catalogUnits";

type Props = {
    value: string;
    onChange: (value: string) => void;
    className: string;
    disabled?: boolean;
    required?: boolean;
    allowEmpty?: boolean;
    id?: string;
};

export function UnitSelect({
                               value,
                               onChange,
                               className,
                               disabled = false,
                               required = false,
                               allowEmpty = false,
                               id,
                           }: Props) {
    const options = value && !UNIT_OPTIONS.includes(value) ? [value, ...UNIT_OPTIONS] : UNIT_OPTIONS;

    return (
        <select id={id} value={value} required={required} disabled={disabled}
                onChange={(event) => onChange(event.target.value)} className={className}>
            {allowEmpty && <option value="">Válassz mértékegységet</option>}
            {options.map((unit) => (
                <option key={unit} value={unit}>
                    {UNIT_DESCRIPTIONS[unit] === unit
                        ? UNIT_LABELS[unit] ?? unit
                        : `${UNIT_LABELS[unit] ?? unit} – ${UNIT_DESCRIPTIONS[unit] ?? unit}`}
                </option>
            ))}
        </select>
    );
}
