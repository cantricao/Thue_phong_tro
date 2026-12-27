package com.example.caotri.mapapplication;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.IntentCompat;
import androidx.core.text.HtmlCompat;

import com.google.android.material.appbar.CollapsingToolbarLayout;

public class DetailLocation extends AppCompatActivity {

    private InfoLocation infoLocation;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        infoLocation = IntentCompat.getParcelableExtra(getIntent(), "details", InfoLocation.class);
        if (infoLocation == null) {
            finish();
            return;
        }
        setTitle(infoLocation.getTitle());
        setContentView(R.layout.activity_detail_location);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        CollapsingToolbarLayout toolbarLayout = findViewById(R.id.toolbar_layout);
        if (toolbarLayout != null && infoLocation.getTitle() != null) {
            toolbarLayout.setTitle(infoLocation.getTitle());
        } else if (toolbar != null && infoLocation.getTitle() != null) {
            toolbar.setTitle(infoLocation.getTitle());
        }

        initViews();
    }

    public void FabClick(View v) {
        setResult(MapsActivity.RESULT_SHOW_DIRECTIONS);
        finish();
    }

    private void initViews() {
        TextView title = findViewById(R.id.Title);
        title.setText(safeText(infoLocation.getTitle()));

        TextView address = findViewById(R.id.Address);
        address.setText(safeText(infoLocation.getAddress()));

        TextView faddress = findViewById(R.id.FormatAddress);
        faddress.setText(safeText(infoLocation.getFormat_address()));

        TextView cost = findViewById(R.id.Cost);
        cost.setText(safeText(infoLocation.getCost()));

        TextView areas = findViewById(R.id.Areas);
        String rawAreas = infoLocation.getAreas();
        if (rawAreas != null && rawAreas.length() > 1) {
            String area = rawAreas.substring(0, rawAreas.length() - 1);
            areas.setText(HtmlCompat.fromHtml(area + "<sup>2</sup>", HtmlCompat.FROM_HTML_MODE_LEGACY));
        } else {
            areas.setText(safeText(rawAreas));
        }

        TextView detail = findViewById(R.id.Detail);
        detail.setText(safeText(infoLocation.getDetail()));

        TextView route = findViewById(R.id.route);
        route.setText("Khoảng cách");

        TextView routeDetail = findViewById(R.id.route_detail);
        routeDetail.setText(infoLocation.getRoute() != null ? infoLocation.getRoute() : "Unknown");

        Button shareButton = findViewById(R.id.share_button);
        shareButton.setOnClickListener(v -> shareListing());
    }

    private void shareListing() {
        StringBuilder shareText = new StringBuilder();
        if (infoLocation.getTitle() != null) {
            shareText.append(infoLocation.getTitle());
        }
        String linkOrAddress = infoLocation.getUrl() != null ? infoLocation.getUrl() : infoLocation.getFormat_address();
        if (linkOrAddress != null && !linkOrAddress.isEmpty()) {
            if (shareText.length() > 0) {
                shareText.append('\n');
            }
            shareText.append(linkOrAddress);
        }
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        sendIntent.putExtra(Intent.EXTRA_TEXT, shareText.toString());
        startActivity(Intent.createChooser(sendIntent, getString(R.string.share)));
    }

    private String safeText(String value) {
        return value != null ? value : "";
    }
}
