import { createBrowserRouter } from "react-router";
import { AppLayout } from "./layout/AppLayout";
import { CompetitionsPage } from "../features/competitions/CompetitionsPage";
import { OverviewPage } from "../features/overview/OverviewPage";
import { PlanningPage } from "../features/scheduling/PlanningPage";
import { SchedulePage } from "../features/scheduling/SchedulePage";

export const router = createBrowserRouter([
  {
    path: "/",
    Component: AppLayout,
    children: [
      { index: true, Component: OverviewPage },
      { path: "competitions", Component: CompetitionsPage },
      { path: "planning", Component: PlanningPage },
      { path: "schedules", Component: SchedulePage },
    ],
  },
]);
