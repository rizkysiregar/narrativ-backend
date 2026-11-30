package com.rizkysiregar.narrativ.notification.internal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import lombok.Data;

/**
 * Author: Habib Rizky Almajid Siregar
 * Date: 07/11/25
 * Description: Programmer
 */

@Data
public class BroadcastNotificationRequest {

    @NotBlank(message = "{validation.title.required}")
    @Size(max = 100, message = "{validation.title.max100}")
    String title;

    // who gets it: the devices of active users on these platforms. Preferred over topic
    BroadcastAudience audience;

    // legacy: an FCM topic name. "global" means audience ALL; any other topic is sent to FCM as before. Needed
    // only when no audience is given
    @Pattern(regexp = "^[a-zA-Z0-9\\-_.~%]{1,100}$", message = "{validation.topic.pattern}")
    String topic;

    @NotBlank(message = "{validation.body.required}")
    @Size(max = 500, message = "{validation.body.max500}")
    String body;
}
