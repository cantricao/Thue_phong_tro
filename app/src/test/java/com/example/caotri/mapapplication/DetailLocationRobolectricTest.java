package com.example.caotri.mapapplication;

import android.content.Intent;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.containsString;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 34)
public class DetailLocationRobolectricTest {
    @Test
    public void displaysListingDetailsAndUnknownRouteFallback() {
        InfoLocation info = new InfoLocation(
                "Phòng trọ Quận 10",
                "3.500.000 đ",
                "25m2",
                "123 Đường 3/2, Quận 10",
                "Gần trường đại học"
        );
        info.setFormat_address("123 Đường 3 Tháng 2, TP.HCM");
        info.setUrl("https://thuephongtro.com/phong-10");

        Intent intent = new Intent(ApplicationProvider.getApplicationContext(), DetailLocation.class);
        intent.putExtra("details", info);

        try (ActivityScenario<DetailLocation> scenario = ActivityScenario.launch(intent)) {
            onView(withId(R.id.Title)).check(matches(withText("Phòng trọ Quận 10")));
            onView(withId(R.id.Cost)).check(matches(withText("3.500.000 đ")));
            onView(withId(R.id.FormatAddress)).check(matches(withText("123 Đường 3 Tháng 2, TP.HCM")));
            onView(withId(R.id.route_detail)).check(matches(withText("Unknown")));
            onView(withId(R.id.Detail)).check(matches(withText(containsString("đại học"))));
            onView(withId(R.id.share_button)).check(matches(isDisplayed()));
        }
    }
}
