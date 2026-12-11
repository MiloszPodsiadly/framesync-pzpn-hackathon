import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ApiError } from "../api/client";
import { ErrorState } from "./primitives";

describe("ErrorState", () => {
  it("shows a safe API problem and retries only when requested", () => {
    const onRetry = vi.fn();
    render(
      <ErrorState
        error={new ApiError(422, { status: 422, detail: "Przedział jest poza zakresem sezonu." })}
        onRetry={onRetry}
      />,
    );

    expect(screen.getByRole("alert")).toHaveTextContent("Przedział jest poza zakresem sezonu.");
    expect(onRetry).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Spróbuj ponownie" }));
    expect(onRetry).toHaveBeenCalledOnce();
  });
});
