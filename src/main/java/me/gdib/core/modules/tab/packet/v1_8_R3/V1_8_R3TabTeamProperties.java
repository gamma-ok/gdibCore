package me.gdib.core.modules.tab.packet.v1_8_R3;

import java.util.Objects;

public final class V1_8_R3TabTeamProperties {

    public static final V1_8_R3TabTeamProperties EMPTY =
            new V1_8_R3TabTeamProperties("", "");

    private final String prefix;
    private final String suffix;

    public V1_8_R3TabTeamProperties(
            String prefix,
            String suffix
    ) {
        this.prefix = Objects.requireNonNull(
                prefix,
                "Prefix cannot be null"
        );

        this.suffix = Objects.requireNonNull(
                suffix,
                "Suffix cannot be null"
        );

        if (prefix.length() > 16) {
            throw new IllegalArgumentException(
                    "Team prefix cannot exceed 16 characters."
            );
        }

        if (suffix.length() > 16) {
            throw new IllegalArgumentException(
                    "Team suffix cannot exceed 16 characters."
            );
        }
    }

    public String getPrefix() {
        return prefix;
    }

    public String getSuffix() {
        return suffix;
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }

        if (!(object instanceof V1_8_R3TabTeamProperties)) {
            return false;
        }

        V1_8_R3TabTeamProperties other =
                (V1_8_R3TabTeamProperties) object;

        return prefix.equals(other.prefix)
                && suffix.equals(other.suffix);
    }

    @Override
    public int hashCode() {
        return Objects.hash(prefix, suffix);
    }
}
