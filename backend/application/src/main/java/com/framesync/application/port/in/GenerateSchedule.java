package com.framesync.application.port.in;

import com.framesync.application.usecase.GenerateScheduleCommand;
import com.framesync.application.usecase.GenerateScheduleResult;

public interface GenerateSchedule {
  GenerateScheduleResult execute(GenerateScheduleCommand command);
}
