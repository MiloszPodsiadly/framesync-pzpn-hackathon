package com.framesync.bootstrap;

import com.framesync.scheduling.CpSatNativeRuntimeCheck;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.framesync")
public class FrameSyncApplication {
  public static void main(String[] args) {
    if (args.length == 1 && "--verify-native-solver".equals(args[0])) {
      CpSatNativeRuntimeCheck.main(args);
      return;
    }
    SpringApplication.run(FrameSyncApplication.class, args);
  }
}
