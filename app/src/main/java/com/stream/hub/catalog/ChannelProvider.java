package com.stream.hub.catalog;

import android.content.Context;
import java.util.List;

public interface ChannelProvider {
    List<Channel> load(Context context) throws Exception;
}
