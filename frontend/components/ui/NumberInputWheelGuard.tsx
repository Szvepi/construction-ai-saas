"use client";

import {useEffect} from "react";

export function NumberInputWheelGuard() {
    useEffect(() => {
        function blurNumberInputOnWheel(event: WheelEvent) {
            const target = event.target;
            if (
                target instanceof HTMLInputElement
                && target.type === "number"
                && document.activeElement === target
            ) {
                target.blur();
            }
        }

        document.addEventListener("wheel", blurNumberInputOnWheel, true);
        return () => document.removeEventListener("wheel", blurNumberInputOnWheel, true);
    }, []);

    return null;
}
