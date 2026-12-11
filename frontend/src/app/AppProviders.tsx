import {
  QueryClient,
  QueryClientProvider,
} from "@tanstack/react-query";
import type { ComponentProps } from "react";
import { RouterProvider } from "react-router";
import { ThemeProvider } from "../shared/theme/ThemeProvider";

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: 1,
      refetchOnWindowFocus: false,
    },
    mutations: {
      retry: 0,
    },
  },
});

type AppProvidersProps = Pick<ComponentProps<typeof RouterProvider>, "router">;

export function AppProviders({ router }: AppProvidersProps) {
  return (
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <RouterProvider router={router} />
      </ThemeProvider>
    </QueryClientProvider>
  );
}
