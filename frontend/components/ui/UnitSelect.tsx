"use client";

import {useEffect, useId, useRef, useState} from "react";
import type {KeyboardEvent} from "react";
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
    const [open, setOpen] = useState(false);
    const [activeIndex, setActiveIndex] = useState(0);
    const rootRef = useRef<HTMLDivElement>(null);
    const triggerRef = useRef<HTMLButtonElement>(null);
    const listboxId = useId();
    const options = value && !UNIT_OPTIONS.includes(value) ? [value, ...UNIT_OPTIONS] : UNIT_OPTIONS;
    const selectedIndex = value ? options.indexOf(value) : -1;
    const activeOptionIndex = Math.max(0, activeIndex);
    const activeOptionId = allowEmpty && activeIndex === -1
        ? `${listboxId}-empty-option`
        : `${listboxId}-option-${activeOptionIndex}`;

    useEffect(() => {
        if (!open) return;

        function closeOnOutsideClick(event: MouseEvent) {
            if (!rootRef.current?.contains(event.target as Node)) {
                setOpen(false);
            }
        }

        document.addEventListener("mousedown", closeOnOutsideClick);
        return () => document.removeEventListener("mousedown", closeOnOutsideClick);
    }, [open]);

    function openList(initialIndex = selectedIndex >= 0 ? selectedIndex : 0) {
        setActiveIndex(initialIndex);
        setOpen(true);
    }

    function choose(valueToSelect: string) {
        onChange(valueToSelect);
        setOpen(false);
        triggerRef.current?.focus();
    }

    function handleTriggerKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
        if (event.key === "ArrowDown" || event.key === "ArrowUp") {
            event.preventDefault();
            if (!open) {
                openList(event.key === "ArrowDown"
                    ? Math.max(selectedIndex, 0)
                    : selectedIndex >= 0 ? selectedIndex : options.length - 1);
                return;
            }
            setActiveIndex((current) => Math.min(
                options.length - 1,
                Math.max(allowEmpty ? -1 : 0, current + (event.key === "ArrowDown" ? 1 : -1)),
            ));
        } else if (event.key === "Home" && open) {
            event.preventDefault();
            setActiveIndex(0);
        } else if (event.key === "End" && open) {
            event.preventDefault();
            setActiveIndex(options.length - 1);
        } else if ((event.key === "Enter" || event.key === " ") && open) {
            event.preventDefault();
            choose(allowEmpty && activeIndex === -1 ? "" : options[activeOptionIndex]);
        } else if (event.key === "Escape" && open) {
            event.preventDefault();
            setOpen(false);
        }
    }

    const selectedLabel = value
        ? UNIT_LABELS[value] ?? value
        : allowEmpty
            ? "Válassz mértékegységet"
            : "Mértékegység";

    return (
        <div ref={rootRef} className="relative w-full">
            <select
                value={value}
                required={required}
                disabled={disabled}
                onChange={(event) => onChange(event.target.value)}
                onInvalid={(event) => {
                    event.preventDefault();
                    triggerRef.current?.focus();
                    setOpen(true);
                }}
                tabIndex={-1}
                aria-hidden="true"
                className="sr-only"
            >
                <option value="">{allowEmpty ? "Válassz mértékegységet" : "Mértékegység"}</option>
                {options.map((unit) => (
                    <option key={unit} value={unit}>
                        {UNIT_LABELS[unit] ?? unit}
                    </option>
                ))}
            </select>
            <button
                ref={triggerRef}
                id={id}
                type="button"
                role="combobox"
                aria-haspopup="listbox"
                aria-expanded={open}
                aria-controls={listboxId}
                aria-activedescendant={open ? activeOptionId : undefined}
                aria-required={required}
                disabled={disabled}
                onClick={() => open ? setOpen(false) : openList()}
                onKeyDown={handleTriggerKeyDown}
                className={`${className} flex items-center justify-between gap-3 text-left transition focus:border-brand-500 focus:outline-none focus:ring-4 focus:ring-brand-500/10 disabled:cursor-not-allowed disabled:opacity-50`}
            >
                <span className={`truncate ${value ? "text-slate-900" : "text-slate-400"}`}>
                    {selectedLabel}
                    {value && UNIT_DESCRIPTIONS[value] && UNIT_DESCRIPTIONS[value] !== value && (
                        <span className="ml-2 text-xs font-normal text-slate-500">
                            {UNIT_DESCRIPTIONS[value]}
                        </span>
                    )}
                </span>
                <svg
                    className={`h-4 w-4 shrink-0 text-slate-400 transition-transform ${open ? "rotate-180" : ""}`}
                    viewBox="0 0 20 20"
                    fill="currentColor"
                    aria-hidden="true"
                >
                    <path fillRule="evenodd" d="M5.22 7.47a.75.75 0 0 1 1.06 0L10 11.19l3.72-3.72a.75.75 0 1 1 1.06 1.06l-4.25 4.25a.75.75 0 0 1-1.06 0L5.22 8.53a.75.75 0 0 1 0-1.06Z" clipRule="evenodd"/>
                </svg>
            </button>
            {open && (
                <div
                    id={listboxId}
                    role="listbox"
                    aria-label="Mértékegységek"
                    className="absolute z-50 mt-2 max-h-64 w-full overflow-y-auto rounded-xl border border-slate-200 bg-white p-1.5 shadow-xl shadow-slate-900/10 ring-1 ring-black/5"
                >
                    {allowEmpty && (
                        <div
                            id={`${listboxId}-empty-option`}
                            role="option"
                            aria-selected={!value}
                            onMouseEnter={() => setActiveIndex(-1)}
                            onClick={() => choose("")}
                            className={`flex cursor-pointer items-center justify-between rounded-lg px-3 py-2.5 text-sm transition ${
                                !value ? "bg-brand-50 text-brand-800" : activeIndex === -1 ? "bg-slate-50 text-slate-900" : "text-slate-500 hover:bg-slate-50"
                            }`}
                        >
                            <span>Válassz mértékegységet</span>
                            {!value && <span className="text-xs font-semibold">Kiválasztva</span>}
                        </div>
                    )}
                    {options.map((unit, index) => {
                        const selected = unit === value;
                        const active = index === activeOptionIndex;
                        return (
                            <div
                                key={unit}
                                id={`${listboxId}-option-${index}`}
                                role="option"
                                aria-selected={selected}
                                onMouseEnter={() => setActiveIndex(index)}
                                onClick={() => choose(unit)}
                                className={`flex cursor-pointer items-center gap-3 rounded-lg px-3 py-2 transition ${
                                    selected
                                        ? "bg-brand-50 text-brand-800"
                                        : active
                                            ? "bg-slate-50 text-slate-900"
                                            : "text-slate-700 hover:bg-slate-50"
                                }`}
                            >
                                <span className="inline-flex min-w-12 justify-center rounded-md bg-slate-100 px-2 py-1 text-sm font-semibold text-slate-800">
                                    {UNIT_LABELS[unit] ?? unit}
                                </span>
                                <span className="min-w-0 flex-1 text-sm">
                                    {UNIT_DESCRIPTIONS[unit] ?? unit}
                                </span>
                                {selected && (
                                    <svg className="h-4 w-4 shrink-0 text-brand-600" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true">
                                        <path fillRule="evenodd" d="M16.704 5.29a1 1 0 0 1 .006 1.414l-7.2 7.26a1 1 0 0 1-1.42.003l-3.8-3.8A1 1 0 0 1 5.704 8.75l3.09 3.09 6.493-6.545a1 1 0 0 1 1.417-.005Z" clipRule="evenodd"/>
                                    </svg>
                                )}
                            </div>
                        );
                    })}
                </div>
            )}
        </div>
    );
}
